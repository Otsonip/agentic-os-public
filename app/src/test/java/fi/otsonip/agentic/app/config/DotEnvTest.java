package fi.otsonip.agentic.app.config;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The key lives in one gitignored file, so the parsing has to be boringly predictable: a quoted
 * value, a CRLF file, a comment, a missing file — each has exactly one sensible answer.
 */
class DotEnvTest {

    @Test
    void readsAPlainLine() {
        assertEquals("abc123", DotEnv.parse("OPENROUTER_API_KEY=abc123\n", "OPENROUTER_API_KEY"));
    }

    @Test
    void stripsQuotesAndCarriageReturns() {
        assertEquals("abc123", DotEnv.parse("OPENROUTER_API_KEY=\"abc123\"\r\n", "OPENROUTER_API_KEY"));
        assertEquals("abc123", DotEnv.parse("export OPENROUTER_API_KEY='abc123'\r\n", "OPENROUTER_API_KEY"));
    }

    @Test
    void ignoresCommentsAndOtherNames() {
        String content = "# a comment\nOTHER=x\nOPENROUTER_API_KEY = real\n";
        assertEquals("real", DotEnv.parse(content, "OPENROUTER_API_KEY"));
        assertEquals("", DotEnv.parse(content, "MISSING"));
    }

    @Test
    void aMissingFileIsEmptyNotAnError() {
        assertEquals("", DotEnv.value("no/such/file.env", "OPENROUTER_API_KEY"));
    }

    @Test
    void propertiesPreferConfigurationOverTheFile() throws Exception {
        Path file = Files.createTempDirectory("dotenv").resolve(".env");
        Files.writeString(file, "OPENROUTER_API_KEY=from-file\n");
        System.setProperty("agentic.env-file", file.toString());
        try {
            AgenticProperties fromFile = new AgenticProperties(null, null, null, null, null, null,
                    null, null, null, null);
            assertEquals("from-file", fromFile.apiKey());
            assertTrue(fromFile.hasKey());

            AgenticProperties explicit = new AgenticProperties(null, null, null, "from-property",
                    null, null, null, null, null, null);
            assertEquals("from-property", explicit.apiKey(),
                    "a deployment that sets the property overrides the file");
        } finally {
            System.clearProperty("agentic.env-file");
        }
    }
}
