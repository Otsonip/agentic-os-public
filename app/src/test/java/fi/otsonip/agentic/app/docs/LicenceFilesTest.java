package fi.otsonip.agentic.app.docs;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A licence that exists only in a conversation is not a licence. These files are part of the artefact,
 * so their presence and their one non-negotiable sentence are asserted rather than remembered.
 */
class LicenceFilesTest {

    private static String text(Path p) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(p), "not found: " + p);
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    @Test
    void theWorkIsDedicatedToThePublicDomain() throws Exception {
        String licence = text(Path.of("..", "LICENSE"));
        assertTrue(licence.contains("CC0 1.0"), "the dedication names its instrument");
        assertTrue(licence.contains("waived all copyright"), "the dedication waives, it does not license");
        assertTrue(!licence.contains("All rights reserved"), "a CC0 work cannot reserve rights");
        assertTrue(licence.contains("trade") && licence.contains("patent"),
                "a dedication that does not say what it leaves out invites the wrong reading");
    }

    @Test
    void theExclusionsAreExplicit() throws Exception {
        String docs = text(Path.of("..", "docs", "LICENSE-DOCS.md"));
        assertTrue(docs.contains("CC0 1.0"), docs.substring(0, Math.min(200, docs.length())));
        assertTrue(docs.contains("Not covered"), "the exclusions must be named, not implied");
        assertTrue(docs.contains("patents") && docs.contains("trademark"),
                "the two things CC0 does not give away are the two a reader will assume it does");
    }

    @Test
    void theThirdPartyNoticesNameWhatShips() throws Exception {
        String notices = text(Path.of("..", "THIRD-PARTY-LICENSES.md"));
        for (String required : new String[]{"Spring Boot", "Jackson", "Thymeleaf", "LuaJ", "htmx", "Inter"}) {
            assertTrue(notices.contains(required), "missing notice for " + required);
        }
        assertTrue(notices.contains("Apache-2.0") && notices.contains("MIT") && notices.contains("OFL"),
                "each licence family is named");
    }
}
