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

import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A conversation with a model that says exactly what the test scripted.
 *
 * <p>The gap this closes: half of the acceptance criteria in `USE-CASES.md` are about what happens
 * across turns ("turn 1 produces no surface event", "the answer is one honest line"). They cannot
 * be proved from the renderer, and they should not be proved against a real provider, which
 * changes its mind between runs. A scripted {@link Llm.Client} plus the real {@link AgentService}
 * loop makes those criteria testable and repeatable.
 *
 * <p>This is a harness, not a mock of the product: every tool, validator, renderer and budget is
 * the shipped one; only the model's words are canned.
 */
final class ConversationHarness {

    /** One listener callback, kept in order so a test can talk about what the user saw and when. */
    record Event(String type, Map<String, Object> data) {
    }

    private final ObjectMapper mapper = new ObjectMapper();
    private final List<Event> events = new ArrayList<>();
    private final Tools tools;
    private final AgentService agent;
    private final AgentSession session;
    private final Scripted model;
    private final fi.otsonip.agentic.core.agent.AgentRegistry agents;

    private ConversationHarness(Llm.Client model, fi.otsonip.agentic.core.agent.AgentRegistry agents) throws Exception {
        this.agents = agents;
        ComponentRegistry registry = ComponentRegistry.standard();
        SimulationEngine engine = new SimulationEngine();
        WorkspaceFs fs = new WorkspaceFs(Files.createTempDirectory("agentic-conversation"));

        ProcessGraph graph;
        try (InputStream in = getClass().getResourceAsStream("/demo/huoltajuus.json")) {
            graph = mapper.readValue(in, ProcessGraph.class);
        }
        tools = new Tools(mapper, registry, new UiValidator(registry), engine,
                Map.of("huoltajuus", graph), fs, new Coordinator());
        this.model = asScripted(model);
        agent = new AgentService(this.model, tools, engine, new UiRenderer(), registry, 14,
                new fi.otsonip.agentic.app.auth.CurrentUser(), agents);
        // Same lookup path as chat(String, ...): an explicit userId here would create a second
        // session that the turn never touches, and the test would read an empty surface.
        session = agent.session("conversation-1");
    }

    static ConversationHarness scripted(Llm.Turn... turns) throws Exception {
        return new ConversationHarness(new Scripted(List.of(turns)), null);
    }

    /** The same conversation, reporting itself to a control-plane registry. */
    static ConversationHarness withRegistry(fi.otsonip.agentic.core.agent.AgentRegistry agents,
                                            Llm.Turn... turns) throws Exception {
        return new ConversationHarness(new Scripted(List.of(turns)), agents);
    }

    /** A conversation with a model that fails, so the failure path is tested as a path. */
    static ConversationHarness withModel(Llm.Client model) throws Exception {
        return new ConversationHarness(model, null);
    }

    /** Keeps lastTools observable even when the test brings its own client. */
    private static Scripted asScripted(Llm.Client client) {
        return client instanceof Scripted s ? s : new Scripted(List.of()) {
            @Override
            public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                return client.chat(messages, tools);
            }

            // A streaming client must keep streaming through the wrapper: without this override the
            // default implementation would flatten every fragment into one delta and the harness
            // would quietly test the wrong thing.
            @Override
            public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools,
                                 java.util.function.Consumer<String> onDelta) {
                return client.chat(messages, tools, onDelta);
            }

            @Override
            public String provider() {
                return client.provider();
            }
        };
    }

    /** Runs one user turn; returns the assistant's final text. */
    String say(String text) {
        return agent.chat("conversation-1", text, (type, data) -> events.add(new Event(type, data)));
    }

    List<Event> events() {
        return List.copyOf(events);
    }

    List<String> types() {
        return events.stream().map(Event::type).toList();
    }

    void clearEvents() {
        events.clear();
    }

    AgentSession session() {
        return session;
    }

    Tools tools() {
        return tools;
    }

    AgentService agent() {
        return agent;
    }

    /** The tools the loop offered the model on its last call — the talk profile offers none. */
    List<Llm.ToolSpec> lastToolsOffered() {
        return model.lastTools;
    }

    /** Says exactly the scripted turn, in order, and repeats the last one if the loop asks again. */
    private static class Scripted implements Llm.Client {
        private final List<Llm.Turn> turns;
        private int index;
        private List<Llm.ToolSpec> lastTools = List.of();

        Scripted(List<Llm.Turn> turns) {
            this.turns = List.copyOf(turns);
        }

        @Override
        public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
            lastTools = List.copyOf(tools);
            return turns.get(Math.min(index++, turns.size() - 1));
        }

        @Override
        public String provider() {
            return "scripted·testi";
        }
    }
}
