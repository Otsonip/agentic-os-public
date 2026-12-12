package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.render.UiRenderer;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The product can say what it is, from a file, and offer to show it — without a paragraph of prose
 * that the model invented.
 */
class SelfKnowledgeTest {

    private final ObjectMapper mapper = new ObjectMapper();

    /** Records what the model was given: the system prompt and the offered tools. */
    private static final class Recorder implements Llm.Client {
        final AtomicReference<String> system = new AtomicReference<>("");
        final AtomicReference<List<String>> tools = new AtomicReference<>(List.of());

        @Override
        public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> specs) {
            system.set(messages.isEmpty() ? "" : String.valueOf(messages.get(0).content()));
            tools.set(specs.stream().map(Llm.ToolSpec::name).toList());
            return Llm.Turn.text("I am agentic·os. Do you want me to show the architecture as a diagram?");
        }

        @Override
        public String provider() {
            return "recorder";
        }
    }

    private AgentService service(Llm.Client client, SelfKnowledge self) throws Exception {
        ComponentRegistry registry = ComponentRegistry.standard();
        SimulationEngine engine = new SimulationEngine();
        ProcessGraph graph;
        try (InputStream in = getClass().getResourceAsStream("/demo/huoltajuus.json")) {
            graph = mapper.readValue(in, ProcessGraph.class);
        }
        Tools tools = new Tools(mapper, registry, new UiValidator(registry), engine,
                Map.of("huoltajuus", graph),
                new WorkspaceFs(Files.createTempDirectory("agentic-self-test")), new Coordinator(),
                null, null, null, self);
        return new AgentService(client, tools, engine, new UiRenderer(), registry, 4)
                .withSelfKnowledge(self);
    }

    @Test
    void theBundledFactsSayWhatTheProductIsAndWhatItWillNotClaim() {
        SelfKnowledge self = SelfKnowledge.bundled(mapper);

        assertFalse(self.isEmpty(), "self/agentic-os.json must ship in the jar");
        String brief = self.brief();
        assertTrue(brief.contains("local-first"), brief);
        assertTrue(brief.contains("bindings"), "the binding claim is in the facts: " + brief);
        assertTrue(brief.contains("not an operating system"), "and so is the limit: " + brief);
        assertTrue(self.visuals().stream().anyMatch(v -> v.graph().equals("architecture")),
                "the architecture view is offered: " + self.visuals());
    }

    @Test
    void aTalkTurnIsGivenTheFactsAndOnlyTheReadOnlySelfTools() throws Exception {
        var client = new Recorder();
        AgentService service = service(client, SelfKnowledge.bundled(mapper));

        service.chat("self-1", "what is this?");

        assertTrue(client.system.get().contains("What you are:"),
                "the facts are in the system prompt: " + client.system.get());
        assertEquals(List.of("self.status", "self.describe"), client.tools.get(),
                "a conversation may read about itself and nothing else: " + client.tools.get());
    }

    @Test
    void theToolPayloadCarriesTheVisualsAndHowToBuildThem() throws Exception {
        SelfKnowledge self = SelfKnowledge.bundled(mapper);

        var payload = self.describe(mapper);
        String json = payload.toString();

        assertTrue(json.contains("\"name\":\"agentic·os\""), json);
        assertTrue(json.contains("\"graph\":\"architecture\""), json);
        assertTrue(json.contains("graph.load"), "the payload says how to show it: " + json);
        assertTrue(json.contains("\"limits\""), "and what it will not claim: " + json);
    }

    @Test
    void askingForTheArchitectureIsABuildRequest() throws Exception {
        assertTrue(AgentService.wantsArtifact("show the architecture as a diagram"),
                "architecture is something to draw, not to describe");
        assertTrue(AgentService.wantsArtifact("show me the architecture"),
                "and the same in English");
        assertFalse(AgentService.wantsArtifact("who are you?"),
                "but 'who are you' is a question, not a drawing");
        assertTrue(AgentService.wantsArtifact("show me the life of one request"),
                "'show me the life of one request' is a drawing request");
        assertTrue(AgentService.offersToBuild("Want me to sketch the architecture as a process map?"),
                "a model that says 'sketch' has offered a view");
        assertTrue(AgentService.isAffirmative("yes"), "and 'yes' is an answer");
    }

    @Test
    void selfViewDrawsTheArchitectureInOneCall() throws Exception {
        ComponentRegistry registry = ComponentRegistry.standard();
        SimulationEngine engine = new SimulationEngine();
        ProcessGraph arch;
        ProcessGraph life;
        ProcessGraph custody;
        try (InputStream in = getClass().getResourceAsStream("/demo/architecture.json")) {
            arch = mapper.readValue(in, ProcessGraph.class);
        }
        try (InputStream in = getClass().getResourceAsStream("/demo/lifecycle.json")) {
            life = mapper.readValue(in, ProcessGraph.class);
        }
        try (InputStream in = getClass().getResourceAsStream("/demo/huoltajuus.json")) {
            custody = mapper.readValue(in, ProcessGraph.class);
        }
        Tools tools = new Tools(mapper, registry, new UiValidator(registry), engine,
                Map.of("architecture", arch, "lifecycle", life, "huoltajuus", custody),
                new WorkspaceFs(Files.createTempDirectory("agentic-self-view")), new Coordinator(),
                null, null, null, SelfKnowledge.bundled(mapper));
        var session = new AgentSession("sv-1", "juho");

        String result = tools.execute(session, new Llm.ToolCall("c1", "self.view",
                "{\"which\":\"architecture\"}"));

        assertTrue(result.contains("\"ok\":true"), "self.view must succeed: " + result);
        assertTrue(session.surface() != null && session.graph() != null,
                "the session now has the architecture graph and a surface");
        assertEquals("architecture", session.graph().id());
        var types = session.surface().components().values().stream().map(c -> c.type()).toList();
        assertTrue(types.contains("GraphCanvas"), "the map has the graph: " + types);
        assertTrue(!types.contains("Histogram"), "and no Monte-Carlo histogram: " + types);
        assertTrue(!types.contains("Slider"), "and no team sliders: " + types);
        assertTrue(!types.contains("MetricCard"), "and no percentile cards: " + types);
    }

    @Test
    void selfViewDrawsTheLifecycleMapToo() throws Exception {
        ComponentRegistry registry = ComponentRegistry.standard();
        SimulationEngine engine = new SimulationEngine();
        ProcessGraph arch;
        ProcessGraph life;
        try (InputStream in = getClass().getResourceAsStream("/demo/architecture.json")) {
            arch = mapper.readValue(in, ProcessGraph.class);
        }
        try (InputStream in = getClass().getResourceAsStream("/demo/lifecycle.json")) {
            life = mapper.readValue(in, ProcessGraph.class);
        }
        Tools tools = new Tools(mapper, registry, new UiValidator(registry), engine,
                Map.of("architecture", arch, "lifecycle", life),
                new WorkspaceFs(Files.createTempDirectory("agentic-lifecycle")), new Coordinator(),
                null, null, null, SelfKnowledge.bundled(mapper));
        var session = new AgentSession("sv-2", "juho");

        String result = tools.execute(session, new Llm.ToolCall("c1", "self.view",
                "{\"which\":\"lifecycle\"}"));

        assertTrue(result.contains("\"ok\":true"), result);
        assertEquals("lifecycle", session.graph().id(), "the second self graph is addressable too");
        assertEquals("map-lifecycle", session.surface().surfaceId(),
                "and it is drawn as a map, not a scenario: " + session.surface().surfaceId());
    }

    @Test
    void aStructureMapRefusesToBeSimulatedOrDressedAsAScenario() throws Exception {
        ComponentRegistry registry = ComponentRegistry.standard();
        SimulationEngine engine = new SimulationEngine();
        ProcessGraph arch;
        try (InputStream in = getClass().getResourceAsStream("/demo/architecture.json")) {
            arch = mapper.readValue(in, ProcessGraph.class);
        }
        Tools tools = new Tools(mapper, registry, new UiValidator(registry), engine,
                Map.of("architecture", arch),
                new WorkspaceFs(Files.createTempDirectory("agentic-structure")), new Coordinator(),
                null, null, null, SelfKnowledge.bundled(mapper));
        var session = new AgentSession("sv-3", "juho");

        // A live model answered "show me the life of one request" with graph.load architecture →
        // simulate.run → ui.template scenario, and the screen filled with P10/P50 for a picture that
        // has no duration. The guard lives in the tools, so a weak model cannot undo the claim.
        String loaded = tools.execute(session, new Llm.ToolCall("c1", "graph.load",
                "{\"name\":\"architecture\"}"));
        assertTrue(loaded.contains("\"ok\":true"), loaded);

        String simulated = tools.execute(session, new Llm.ToolCall("c2", "simulate.run", "{}"));
        assertTrue(simulated.contains("\"ok\":false"), simulated);
        assertTrue(simulated.contains("structure map"), simulated);

        String scenario = tools.execute(session, new Llm.ToolCall("c3", "ui.template",
                "{\"name\":\"scenario\"}"));
        assertTrue(scenario.contains("\"ok\":false"), scenario);
        assertTrue(scenario.contains("self.view"), "the correction names the right tool: " + scenario);

        String map = tools.execute(session, new Llm.ToolCall("c4", "self.view",
                "{\"which\":\"architecture\"}"));
        assertTrue(map.contains("\"ok\":true"), map);
        assertEquals("map-architecture", session.surface().surfaceId());
    }
}
