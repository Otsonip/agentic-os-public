package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.auth.CurrentUser;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.render.UiRenderer;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Two people in the same browser must not share a conversation.
 *
 * <p>Spring keeps the same HTTP session id across a re-login, so keying sessions by that id alone
 * would hand the next user the previous transcript. The key therefore carries the user.
 */
class SessionIsolationTest {

    private static final class SwitchableUser extends CurrentUser {
        private String name;

        SwitchableUser(String name) {
            this.name = name;
        }

        void as(String name) {
            this.name = name;
        }

        @Override
        public String username() {
            return name;
        }
    }

    @Test
    void sameHttpSessionDifferentUsersGetDifferentConversations() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ComponentRegistry registry = ComponentRegistry.standard();
        SimulationEngine engine = new SimulationEngine();
        Tools tools = new Tools(mapper, registry, new UiValidator(registry), engine, Map.of(),
                new WorkspaceFs(Files.createTempDirectory("agentic-session-test")), new Coordinator());

        SwitchableUser user = new SwitchableUser("alice");
        Llm.Client client = new Llm.Client() {
            @Override
            public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                return Llm.Turn.text("moi");
            }

            @Override
            public String provider() {
                return "test";
            }
        };
        AgentService service = new AgentService(client, tools, engine, new UiRenderer(), registry, 3, user);

        AgentSession alice = service.session("SAME-HTTP-SESSION");
        alice.say("user", "alice kysyy");

        user.as("bob");
        AgentSession bob = service.session("SAME-HTTP-SESSION");

        assertNotSame(alice, bob, "different users must not share a session object");
        assertEquals("bob", bob.userId());
        assertTrue(bob.chat().isEmpty(), "bob must not see alice's transcript");

        user.as("alice");
        assertEquals(alice, service.session("SAME-HTTP-SESSION"), "alice gets her own conversation back");
        assertEquals(1, service.session("SAME-HTTP-SESSION").chat().size());
    }

    @Test
    void anonymousSessionsStillWork() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ComponentRegistry registry = ComponentRegistry.standard();
        SimulationEngine engine = new SimulationEngine();
        Tools tools = new Tools(mapper, registry, new UiValidator(registry), engine, Map.of(),
                new WorkspaceFs(Files.createTempDirectory("agentic-session-test")), new Coordinator());
        Llm.Client client = new Llm.Client() {
            @Override
            public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                return Llm.Turn.text("x");
            }

            @Override
            public String provider() {
                return "test";
            }
        };
        AgentService service = new AgentService(client, tools, engine, new UiRenderer(), registry, 3);

        assertEquals(service.session("s1"), service.session("s1"));
    }
}
