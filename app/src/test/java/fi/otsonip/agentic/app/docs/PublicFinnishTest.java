package fi.otsonip.agentic.app.docs;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The public export is English-only, and a handful of files are Finnish on purpose: a word list that finds
 * Finnish, a statute quoted as evidence, a phrase a person actually types. Those are declared in
 * {@code docs/PUBLIC-FINNISH.txt} so they can be reviewed as a list instead of being smuggled past the gate.
 *
 * <p>An allowlist with no test is a list that grows. This one has a ceiling, a reason per line, and a
 * check that every line names a file that exists — a stale declaration would let the export keep a file
 * it no longer contains, and nobody would notice.
 */
class PublicFinnishTest {

    private static final Path ROOT = Path.of("..").toAbsolutePath().normalize();
    private static final int CEILING = 20;

    private record Line(String path, String reason) {
    }

    private List<Line> declarations() throws IOException {
        List<Line> out = new ArrayList<>();
        for (String raw : Files.readAllLines(ROOT.resolve("docs/PUBLIC-FINNISH.txt"))) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int tab = line.indexOf('\t');
            assertTrue(tab > 0, "a declaration is '<path><TAB><reason>', and this one is not: " + line);
            out.add(new Line(line.substring(0, tab).strip(), line.substring(tab + 1).strip()));
        }
        return out;
    }

    @Test
    void everyDeclarationNamesAFileThatExistsAndSaysWhy() throws IOException {
        List<Line> declarations = declarations();
        assertFalse(declarations.isEmpty(), "the export needs the declarations it was given");

        for (Line d : declarations) {
            assertTrue(Files.exists(ROOT.resolve(d.path())),
                    "declared but not in the repository: " + d.path());
            assertTrue(d.reason().length() >= 20,
                    "a reason has to say something a reviewer can weigh: " + d.path());
        }
    }

    @Test
    void theListIsSmallEnoughToRead() throws IOException {
        List<Line> declarations = declarations();
        // A ceiling is the only thing that keeps an allowlist honest: without one, "declare it" becomes the
        // easy path and the translation stops happening.
        assertTrue(declarations.size() <= CEILING,
                declarations.size() + " declarations; the ceiling is " + CEILING + ". Translate, or argue for the file.");
    }

    @Test
    void aDeclarationThatIsOnlyACommentWouldBeAnExcuse() throws IOException {
        // These three carry no Finnish by design and must never appear here: the day someone adds them is
        // the day the list stopped meaning "Finnish as material".
        List<String> paths = declarations().stream().map(Line::path).toList();
        for (String forbidden : List.of("README.md", "docs/PRODUCT.md", "docs/FEATURES.md")) {
            assertEquals(false, paths.contains(forbidden), "not material, not declared: " + forbidden);
        }
    }
}
