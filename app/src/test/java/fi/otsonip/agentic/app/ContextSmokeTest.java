package fi.otsonip.agentic.app;

import fi.otsonip.agentic.app.agent.Tools;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The context starts, or every other test is a story about code that never ran.
 *
 * <p>This exists because a bean method once referenced a variable it did not have: the compiler accepted the
 * file, 727 tests passed, and the application died at start-up with {@code Unresolved compilation problem}.
 * No unit test can see that; only wiring the context can.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "agentic.llm=stub",
        "agentic.auth.mode=dev"
})
class ContextSmokeTest {

    private static final Path DATA = tempDir();

    private static Path tempDir() {
        try {
            return Files.createTempDirectory("agentic-smoke");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void data(DynamicPropertyRegistry registry) {
        registry.add("agentic.data-dir", () -> DATA.toString());
    }

    @Autowired
    private ApplicationContext context;

    @Autowired
    private Tools tools;

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate http;

    @Test
    void theContextStartsAndTheBeansTheRuntimeNeedsAreWired() {
        assertNotNull(context, "the context did not start");
        assertNotNull(tools, "the tool catalog is not a bean");
        assertTrue(context.getBeanDefinitionCount() > 50,
                "a context this small is a stub, not the application: " + context.getBeanDefinitionCount());
    }

    @Test
    void theFrontDoorAnswersWithoutASessionAndInEnglish() {
        String html = http.getForObject("http://127.0.0.1:" + port + "/", String.class);

        assertNotNull(html, "the landing page returned nothing");
        assertTrue(html.contains("agentic"), "the front door does not name the product");
        assertTrue(html.contains("lang=\"en\""), "the product's language is English");
    }

    @Test
    void theToolsTheModelIsOfferedExistInTheCatalog() {
        // The offered list is a boundary; a name in it that the executor does not know is a dead tool.
        var names = tools.specs().stream().map(fi.otsonip.agentic.app.llm.Llm.ToolSpec::name).toList();

        assertTrue(names.contains("ui.render"), "no renderer in the catalog: " + names);
        assertTrue(names.contains("search.tools"), "progressive disclosure needs search.tools");
        assertTrue(names.contains("ops.propose"), "the analysis loop has no tool");
    }
}
