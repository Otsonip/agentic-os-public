package fi.otsonip.agentic.spec;

import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class SandboxSteps {

    private Path root;
    private WorkspaceFs fs;
    private RuntimeException failure;

    @Before
    public void makeWorkspace() throws IOException {
        root = Files.createTempDirectory("agentic-sandbox-");
        fs = new WorkspaceFs(root.resolve("ws"));
        failure = null;
    }

    @After
    public void cleanUp() {
        if (root == null) {
            return;
        }
        try (var walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // temp dir cleanup is best effort
                }
            });
        } catch (IOException ignored) {
            // temp dir cleanup is best effort
        }
    }

    @Given("a workspace directory")
    public void workspaceDirectory() {
        assertNotNull(fs);
        assertTrue(Files.isDirectory(fs.root()));
    }

    @When("the agent writes {string} with {string}")
    public void write(String path, String content) {
        try {
            fs.write(path, content);
            failure = null;
        } catch (RuntimeException e) {
            failure = e;
        }
    }

    @When("the agent writes {int} megabytes into {string}")
    public void writeBig(int megabytes, String path) {
        String blob = "x".repeat(megabytes * 1024 * 1024);
        try {
            fs.write(path, blob);
            failure = null;
        } catch (RuntimeException e) {
            failure = e;
        }
    }

    @Then("reading {string} returns {string}")
    public void readReturns(String path, String expected) {
        assertEquals(expected, fs.read(path));
    }

    @Then("the sandbox refuses the path")
    public void refusesPath() {
        assertNotNull(failure, "expected the sandbox to refuse the path");
        assertTrue(failure instanceof WorkspaceFs.SandboxException,
                "expected SandboxException, got " + failure.getClass().getSimpleName());
        assertTrue(failure.getMessage().contains("not allowed"),
                "unexpected message: " + failure.getMessage());
    }

    @Then("the sandbox refuses the content")
    public void refusesContent() {
        assertNotNull(failure, "expected the sandbox to refuse the content");
        assertTrue(failure.getMessage().contains("too large"),
                "unexpected message: " + failure.getMessage());
    }
}
