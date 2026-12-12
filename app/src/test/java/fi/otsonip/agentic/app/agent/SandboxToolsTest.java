package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.sandbox.Sandbox;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import fi.otsonip.agentic.core.registry.UiValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W5.2: the sandbox tools, and the limit that matters — a write through {@code sandbox.fs.*} must not
 * appear in the host workspace, and the host tools must not appear in the sandbox.
 */
class SandboxToolsTest {

    /** Records the command, answers with canned output, and keeps its own file tree. */
    private static final class FakeSandbox implements Sandbox {
        final List<String> commands = new ArrayList<>();
        final WorkspaceFs files;
        String stdout = "hi from the box";
        String stderr = "";
        int exit = 0;

        FakeSandbox(Path root) throws Exception {
            this.files = new WorkspaceFs(root);
        }

        @Override
        public Outcome exec(String command, int timeoutSeconds) {
            commands.add(command + " @" + timeoutSeconds);
            return new Outcome(exit, stdout, stderr, 7);
        }

        @Override
        public WorkspaceFs files() {
            return files;
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public String describe() {
            return "fake";
        }

        @Override
        public List<String> toolNames() {
            return List.of("sandbox.exec", "sandbox.fs.read", "sandbox.fs.write", "sandbox.fs.list");
        }
    }

    private Tools tools(Path hostWorkspace) throws Exception {
        return new Tools(new ObjectMapper(), ComponentRegistry.standard(),
                new UiValidator(ComponentRegistry.standard()), new SimulationEngine(),
                Map.<String, ProcessGraph>of(), new WorkspaceFs(hostWorkspace), new Coordinator());
    }

    private static Llm.ToolCall call(String name, String json) {
        return new Llm.ToolCall("c-" + name, name, json);
    }

    private static List<String> names(Tools tools) {
        return tools.specs().stream().map(Llm.ToolSpec::name).toList();
    }

    @Test
    void withoutASandboxTheToolsAreNotEvenOffered(@TempDir Path dir) throws Exception {
        Tools tools = tools(dir.resolve("host"));
        List<String> offered = names(tools);
        assertFalse(offered.stream().anyMatch(n -> n.startsWith("sandbox.")), offered.toString());
        assertTrue(offered.contains("host.fs.write"), offered.toString());

        String answer = tools.execute(new AgentSession("s", "juho"),
                call("sandbox.exec", "{\"command\":\"echo hi\"}"));
        assertTrue(answer.contains("\"ok\":false"), answer);
        assertTrue(answer.contains("no sandbox is configured"), answer);
    }

    @Test
    void withASandboxFourMoreToolsAppearAndTheHostOnesStay(@TempDir Path dir) throws Exception {
        Tools tools = tools(dir.resolve("host"));
        tools.sandbox = new FakeSandbox(dir.resolve("box"));
        List<String> offered = names(tools);
        for (String name : List.of("sandbox.exec", "sandbox.fs.read", "sandbox.fs.write", "sandbox.fs.list")) {
            assertTrue(offered.contains(name), name + " missing from " + offered);
        }
        assertTrue(offered.contains("host.fs.write"), "host tools are not replaced, they are a separate family");
    }

    @Test
    void execReportsExitCodeOutputAndTime(@TempDir Path dir) throws Exception {
        Tools tools = tools(dir.resolve("host"));
        FakeSandbox box = new FakeSandbox(dir.resolve("box"));
        tools.sandbox = box;

        String answer = tools.execute(new AgentSession("s", "juho"),
                call("sandbox.exec", "{\"command\":\"mvn -q test\",\"timeoutSeconds\":45}"));

        assertTrue(answer.contains("hi from the box"), answer);
        assertTrue(answer.contains("\"exit\":0"), answer);
        assertTrue(answer.contains("\"ms\":7"), answer);
        assertEquals(List.of("mvn -q test @45"), box.commands);
    }

    @Test
    void aFailingCommandIsReportedNotThrown(@TempDir Path dir) throws Exception {
        Tools tools = tools(dir.resolve("host"));
        FakeSandbox box = new FakeSandbox(dir.resolve("box"));
        box.exit = 1;
        box.stderr = "compile error";
        tools.sandbox = box;

        String answer = tools.execute(new AgentSession("s", "juho"),
                call("sandbox.exec", "{\"command\":\"mvn test\"}"));
        assertTrue(answer.contains("compile error"), answer);
        assertTrue(answer.contains("exit 1"), answer);
    }

    @Test
    void sandboxWritesDoNotReachTheHostWorkspace(@TempDir Path dir) throws Exception {
        Path host = dir.resolve("host");
        Path box = dir.resolve("box");
        Tools tools = tools(host);
        tools.sandbox = new FakeSandbox(box);

        String answer = tools.execute(new AgentSession("s", "juho"),
                call("sandbox.fs.write", "{\"path\":\"notes.md\",\"content\":\"# inside\"}"));

        assertTrue(answer.contains("\"ok\":true"), answer);
        assertTrue(Files.exists(box.resolve("notes.md")), "the file belongs to the sandbox workspace");
        assertFalse(Files.exists(host.resolve("notes.md")), "and must not appear in the host workspace");
    }

    @Test
    void aDependencyRequestIsQueuedAndNeverInstalled(@TempDir Path dir) throws Exception {
        Tools tools = tools(dir.resolve("host"));
        tools.sandbox = new FakeSandbox(dir.resolve("box"));
        tools.sandboxDeps = new fi.otsonip.agentic.core.sandbox.SandboxDeps(
                dir.resolve("data/sandbox-deps.json"), dir.resolve("sandbox/deps.lock"));

        assertTrue(names(tools).contains("sandbox.deps.request"));
        String answer = tools.execute(new AgentSession("s", "juho"),
                call("sandbox.deps.request", "{\"package\":\"requests\",\"version\":\"2.32.3\","
                        + "\"reason\":\"the build needs HTTP\"}"));

        assertTrue(answer.contains("\"installed\":false"), answer);
        assertTrue(answer.contains("queued for approval"), answer);
        assertFalse(Files.exists(dir.resolve("sandbox/deps.lock")), "a request must not lock anything");
    }

    @Test
    void theSandboxSeesWorkAndTheToolSaysSo(@TempDir Path dir) throws Exception {
        Tools tools = tools(dir.resolve("host"));
        tools.sandbox = new FakeSandbox(dir.resolve("box"));
        String answer = tools.execute(new AgentSession("s", "juho"),
                call("sandbox.fs.write", "{\"path\":\"a.txt\",\"content\":\"x\"}"));
        assertTrue(answer.contains("\"where\":\"/work\""), answer);
    }
}
