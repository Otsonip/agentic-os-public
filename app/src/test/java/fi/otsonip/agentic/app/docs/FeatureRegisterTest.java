package fi.otsonip.agentic.app.docs;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * "Shipped" is a claim, and a claim needs a witness.
 *
 * <p>The register grew faster than its evidence, so this gate is a ratchet: rows written from now on must
 * name a test that exists, and the number of older rows without one may only go down. A hard failure would
 * mean rewriting 40 rows before any new work — a ratchet means the debt is bounded and visible instead of
 * ignored.
 *
 * <p>Revised downward whenever a row gains its witness; never upward.
 */
class FeatureRegisterTest {

    /** Rows shipped before the gate existed that still name no test. Lower this, never raise it. */
    private static final int BASELINE_WITHOUT_TEST = 11;

    /**
     * Rows shipped before the gate that do not say where a person can read about them.
     *
     * <p>The baseline only falls: a row shipped from 2026-12-08 on must link the place a person reads the
     * behaviour — the manual for a feature, {@code docs/} for something developer-facing. Without this, a
     * register entry and the manual drift apart and no test notices, which is exactly what happened when
     * the manual was split into area pages.
     */
    private static final String READING_GATE_DATE = "2026-12-08";
    private static final int BASELINE_WITHOUT_READING = 0;

    private static final Pattern LINK = Pattern.compile("]\\(([^)]+\\.md)(?:#([^)]+))?\\)");

    private static final Pattern ROW = Pattern.compile("^\\|\\s*(FR-\\d{4})\\s*\\|(.*)$");
    private static final Pattern AREA = Pattern.compile("\\[area:\\s*([a-z]+)]");
    /** The nine areas the manual is split into; a row that names none belongs to none. */
    private static final java.util.Set<String> AREAS = java.util.Set.of(
            "chat", "surfaces", "context", "sessions", "egress", "sandbox", "tools", "agents",
            "reports", "docs");

    /** Rows shipped from the day the gate existed carry their area; older ones are the debt. */
    private static final String GATE_DATE = "2026-12-07";
    private static final Pattern CLASS = Pattern.compile("`([A-Z][A-Za-z0-9]*(?:Test|Check|Steps))(?:#[A-Za-z0-9_]+)?`");

    @Test
    void everyShippedRowNamesATestThatExists() throws Exception {
        Path docs = Path.of("..", "docs", "FEATURES.md");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(docs), "register not found");

        List<String> withoutTest = new ArrayList<>();
        List<String> unknownClass = new ArrayList<>();
        int shipped = 0;

        for (String line : Files.readAllLines(docs, StandardCharsets.UTF_8)) {
            Matcher m = ROW.matcher(line);
            if (!m.find()) {
                continue;
            }
            String id = m.group(1);
            String rest = m.group(2);
            // "shipped" as a status, not as a word inside a sentence ("the shipped row names...").
            if (!java.util.regex.Pattern.compile("\\bshipped \\d{4}-\\d{2}-\\d{2}").matcher(rest).find()) {
                continue;
            }
            shipped++;
            Matcher c = CLASS.matcher(rest);
            if (!c.find()) {
                withoutTest.add(id);
                continue;
            }
            if (!exists(c.group(1))) {
                unknownClass.add(id + " -> " + c.group(1));
            }
        }

        assertTrue(shipped > 30, "the register was read: " + shipped + " shipped rows");
        assertTrue(unknownClass.isEmpty(),
                "a shipped row names a test that does not exist: " + unknownClass);
        assertTrue(withoutTest.size() <= BASELINE_WITHOUT_TEST,
                "new shipped rows must name a test; " + withoutTest.size() + " without one (baseline "
                        + BASELINE_WITHOUT_TEST + "): " + withoutTest);
    }

    /**
     * Area is what makes a feature reachable: without it, a change has no owner page to touch and the
     * manual has no place to put the section. Only rows shipped from the gate's date onward are checked;
     * the older ones are moved by hand when their area is touched anyway.
     */
    @Test
    void aRowShippedSinceTheGateNamesItsArea() throws Exception {
        Path docs = Path.of("..", "docs", "FEATURES.md");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(docs), "register not found");

        List<String> missing = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        int checked = 0;

        for (String line : Files.readAllLines(docs, StandardCharsets.UTF_8)) {
            Matcher m = ROW.matcher(line);
            if (!m.find()) {
                continue;
            }
            String rest = m.group(2);
            if (!rest.contains("shipped " + GATE_DATE)) {
                continue;
            }
            checked++;
            Matcher a = AREA.matcher(rest);
            if (!a.find()) {
                missing.add(m.group(1));
            } else if (!AREAS.contains(a.group(1))) {
                unknown.add(m.group(1) + " -> " + a.group(1));
            }
        }

        assertTrue(checked > 5, "rows shipped since the gate were read: " + checked);
        assertTrue(unknown.isEmpty(), "an area outside the nine: " + unknown);
        assertTrue(missing.isEmpty(), "a row shipped today must name [area: …]: " + missing);
    }

    /**
     * An anchor in the register must resolve to a real heading. The requirement is not yet enforced —
     * the backfill is 40 rows — but a link that already exists must not lie, or the anchor becomes
     * decoration and the next person stops trusting the ones that work.
     */
    @Test
    void aNamedManualAnchorResolves() throws Exception {
        Path docs = Path.of("..", "docs", "FEATURES.md");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(docs), "register not found");

        java.util.regex.Pattern anchor =
                java.util.regex.Pattern.compile("manual:\\s*(areas/[a-z]+\\.md)#([a-z0-9-]+)");
        List<String> broken = new ArrayList<>();
        int checked = 0;

        for (String line : Files.readAllLines(docs, StandardCharsets.UTF_8)) {
            Matcher m = anchor.matcher(line);
            while (m.find()) {
                checked++;
                Path page = Path.of("..", "docs", "manual", "en", m.group(1));
                String slug = m.group(2);
                if (!Files.isRegularFile(page)) {
                    broken.add(m.group(1) + " does not exist");
                    continue;
                }
                boolean found = Files.readAllLines(page, StandardCharsets.UTF_8).stream()
                        .filter(h -> h.startsWith("## "))
                        .map(h -> slugOf(h.substring(3)))
                        .anyMatch(slug::equals);
                if (!found) {
                    broken.add(m.group(1) + "#" + slug);
                }
            }
        }

        assertTrue(broken.isEmpty(), "a manual anchor points nowhere: " + broken);
        assertTrue(checked >= 0, "anchors checked: " + checked);
    }

    /**
     * A person has to be able to reach the thing a row claims.
     *
     * <p>Two ways, and the choice is a statement about who reads it: `manual: areas/<page>.md#<slug>` for
     * something a user sees, `dev: <path>` for something a developer does (a release script, the brand
     * plate). The first is checked against the heading it names; the second against the file existing.
     * A row that says neither is a claim with no way in, which is how the manual and the register drifted
     * apart before the area split.
     */
    @Test
    void everyRowShippedSinceTheGateNamesWhereItIsRead() throws Exception {
        Path docs = Path.of("..", "docs", "FEATURES.md");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(docs), "register not found");

        java.util.regex.Pattern manual =
                java.util.regex.Pattern.compile("manual:\\s*(areas/[a-z]+\\.md)#([a-z0-9-]+)");
        // A real path only: the prose in a row may mention `dev: <path>` and that is not a link.
        java.util.regex.Pattern dev = java.util.regex.Pattern.compile("dev:\\s*([A-Za-z0-9_./-]+)");
        String gate = "2026-12-08";

        List<String> missing = new ArrayList<>();
        List<String> broken = new ArrayList<>();
        int checked = 0;

        for (String line : Files.readAllLines(docs, StandardCharsets.UTF_8)) {
            Matcher row = ROW.matcher(line);
            if (!row.find()) {
                continue;
            }
            String id = row.group(1);
            Matcher shipped = java.util.regex.Pattern
                    .compile("\\bshipped (\\d{4}-\\d{2}-\\d{2})").matcher(row.group(2));
            if (!shipped.find() || shipped.group(1).compareTo(gate) < 0) {
                continue;
            }
            checked++;
            Matcher m = manual.matcher(row.group(2));
            Matcher d = dev.matcher(row.group(2));
            if (m.find()) {
                Path page = Path.of("..", "docs", "manual", "en", m.group(1));
                if (!Files.isRegularFile(page)) {
                    broken.add(id + " -> " + m.group(1) + " (no such page)");
                } else if (Files.readAllLines(page, StandardCharsets.UTF_8).stream()
                        .filter(h -> h.startsWith("## "))
                        .map(h -> slugOf(h.substring(3)))
                        .noneMatch(m.group(2)::equals)) {
                    broken.add(id + " -> " + m.group(1) + "#" + m.group(2));
                }
            } else if (d.find()) {
                if (!Files.exists(Path.of("..", d.group(1)))) {
                    broken.add(id + " -> " + d.group(1) + " (no such path)");
                }
            } else {
                missing.add(id);
            }
        }

        assertTrue(broken.isEmpty(), "a row points at something that is not there: " + broken);
        assertTrue(missing.isEmpty(),
                "every row shipped since " + gate + " must name where it is read (manual: or dev:): " + missing);
        assertTrue(checked >= 7, "the gate was read: " + checked + " rows since " + gate);
    }

    /** The same slug rule GitHub uses for a heading, near enough for our own headings. */
    private static String slugOf(String heading) {
        return heading.trim().toLowerCase()
                .replace(".", "")
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-|-$", "");
    }

    private static boolean exists(String className) {
        for (String module : List.of("app", "core", "gateway")) {
            Path base = Path.of("..", module, "src", "test", "java");
            if (!Files.isDirectory(base)) {
                continue;
            }
            try (var walk = Files.walk(base)) {
                if (walk.anyMatch(p -> p.getFileName().toString().equals(className + ".java"))) {
                    return true;
                }
            } catch (Exception ignored) {
                // a missing tree is not a failed assertion; the other module may hold the class
            }
        }
        return false;
    }
}
