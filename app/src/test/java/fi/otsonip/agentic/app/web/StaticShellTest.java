package fi.otsonip.agentic.app.web;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The static shell is a closed set (§3.1 of the plan).
 *
 * <p>Everything except the shell, chat and auth is supposed to be a generated surface. This test is
 * the mechanical guard for that rule: a new Thymeleaf page — a hand-written "feature screen" — fails
 * the build until someone adds it here deliberately and justifies it.
 */
class StaticShellTest {

    /** Shell + auth + the bootstrap settings page. Nothing else may be a hand-written page. */
    private static final Set<String> ALLOWED = new LinkedHashSet<>(Set.of(
            "home",      // start page, must work without a model
            "chat",      // chat frame; the transcript inside is a surface
            "view",      // workspace frame; the content is a surface
            "shell",     // the OS bar fragment
            "version-bar", // fragment of the surface frame: time travel is chrome, not a view
            "login",     // cannot be generated: no model before login
            "signup",
            "settings",  // bootstrap exception: a broken key must be fixable without a model
            "reports",   // the harness's own queue: a page for reporting failures must not depend on
            "report",    // the thing that failed, so it cannot be a surface the model renders
            "network",   // the audit view: it must show what happened even when the thing that
                         // happened was the agent drawing something wrong
            "context",   // the context view: it must work when the context is the thing that is wrong
            "sessions",  // the history view: it reads files, so a broken model cannot hide it
            "ops"        // efficiency: it reads the ledger, so the same rule applies
    ));

    @Test
    void noHandWrittenFeaturePages() throws IOException {
        Path templates = Path.of("src/main/resources/templates");
        assertTrue(Files.isDirectory(templates), "templates directory not found from " + Path.of("").toAbsolutePath());

        Set<String> found = new LinkedHashSet<>();
        try (Stream<Path> files = Files.list(templates)) {
            files.filter(p -> p.getFileName().toString().endsWith(".html"))
                    .forEach(p -> found.add(p.getFileName().toString().replace(".html", "")));
        }

        Set<String> unexpected = new LinkedHashSet<>(found);
        unexpected.removeAll(ALLOWED);

        assertTrue(unexpected.isEmpty(),
                "new static page(s) " + unexpected + " — a feature screen must be a generated surface, "
                        + "not a template. Add to ALLOWED only with a documented reason.");
        assertEquals(ALLOWED, found, "an allowed template is missing: the shell has a hole");
    }
}
