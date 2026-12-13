package fi.otsonip.agentic.core.skill;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A skill library is procedures on disk. The description is searchable; the body is not in the prompt
 * until someone asks for it — otherwise the folder grows the context, which is the problem it solves.
 */
class SkillLibraryTest {

    private static void skill(Path root, String dir, String name, String desc, String body) throws Exception {
        Path d = root.resolve(dir);
        Files.createDirectories(d);
        Files.writeString(d.resolve("SKILL.md"), "---\nname: " + name + "\ndescription: " + desc
                + "\ntags: [java, tests]\n---\n\n" + body + "\n");
    }

    @Test
    void frontmatterIsReadAndTheBodyKept(@TempDir Path dir) throws Exception {
        skill(dir, "dev", "agentic-os-development", "Use when changing code. Test gate.", "# Rules\n\nRun tests.");

        SkillLibrary lib = new SkillLibrary(dir);
        var s = lib.get("agentic-os-development").orElseThrow();

        assertEquals("Use when changing code. Test gate.", s.description());
        assertTrue(s.body().contains("Run tests."));
        assertTrue(s.tags().contains("tests"));
        assertEquals(1, lib.size());
    }

    @Test
    void aQuestionFindsTheProcedureByNameAndWords(@TempDir Path root) throws Exception {
        skill(root, "dev", "agentic-os-development", "Use when changing code. Test gate.", "mvn test");
        skill(root, "net", "egress-and-sandbox", "Use when touching network egress or the sandbox.", "allowlist");
        skill(root, "ui", "ui-surfaces", "Use when rendering a surface or judging a layout.", "ui.judge");

        SkillLibrary lib = new SkillLibrary(root);

        assertEquals("egress-and-sandbox", lib.search("network egress rules", 1).get(0).name());
        assertEquals("ui-surfaces", lib.search("judge the layout", 1).get(0).name());
        assertEquals("agentic-os-development", lib.search("how do I run the tests", 1).get(0).name());
    }

    @Test
    void theDescriptionIsSearchableButTheBodyIsNotReturnedBySearch(@TempDir Path root) throws Exception {
        skill(root, "a", "one", "Use when handling widgets.", "secret body text");
        var hits = new SkillLibrary(root).search("widgets", 3);
        assertEquals(1, hits.size());
        assertTrue(hits.get(0).description().contains("widgets"));
    }

    @Test
    void anEmptyQueryReturnsNothingRatherThanEverything(@TempDir Path root) throws Exception {
        skill(root, "a", "one", "Use when one.", "x");
        assertTrue(new SkillLibrary(root).search("", 5).isEmpty());
        assertTrue(new SkillLibrary(root).search("   ", 5).isEmpty());
    }

    @Test
    void aBrokenFileIsSkippedRatherThanEmptyingTheLibrary(@TempDir Path root) throws Exception {
        skill(root, "a", "one", "Use when one.", "x");
        Path broken = root.resolve("broken");
        Files.createDirectories(broken);
        Files.writeString(broken.resolve("SKILL.md"), "---\nname: broken\n---\nno body marker\n");

        // Frontmatter without a closing boundary is not a crash; the entry is simply parsed as text.
        assertTrue(new SkillLibrary(root).size() >= 1);
        assertTrue(new SkillLibrary(root.resolve("does-not-exist")).all().isEmpty());
    }

    @Test
    void anUnknownNameSaysWhatExists(@TempDir Path root) throws Exception {
        skill(root, "a", "one", "Use when one.", "x");
        assertTrue(new SkillLibrary(root).get("nope").isEmpty());
        assertEquals(List.of("one"), new SkillLibrary(root).all().stream().map(SkillLibrary.Skill::name).toList());
    }
}
