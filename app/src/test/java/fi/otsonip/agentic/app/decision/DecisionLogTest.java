package fi.otsonip.agentic.app.decision;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Recording writes to the document that owns the decision — atomically, once, and only if known. */
class DecisionLogTest {

    private static final String DOC = """
            # FEATURES

            ## 10. Waiting for a decision

            | Question | What it decides | Owner |
            |---|---|---|
            | O28 | the voice, chosen later | Juho |
            | O29 | a second row | Juho |

            ### 10.1 Decision log (append-only)

            | Date | ID | Choice | Reason | Who |
            |---|---|---|---|---|
            | 2026-12-01 | O1 | b | an earlier decision | Juho |

            Settled 2026-12-01: one decision.
            """;

    /**
     * The titles are prose and prose gets translated. The parser must key on the number, or the day the
     * document is translated the recorder silently starts refusing — which is what happened once.
     */
    @Test
    void theSectionIsFoundWhateverItsTitleSays() throws Exception {
        Path file = Files.createTempDirectory("decision-log-titles").resolve("FEATURES.md");
        Files.writeString(file, """
                # FEATURES

                ## 10. Whatever this section is called today

                | Question | What it decides | Owner |
                |---|---|---|
                | O28 | the voice | Juho |

                ### 10.1 And this one too

                | Date | ID | Choice | Reason | Who |
                |---|---|---|---|---|
                | 2026-12-01 | O1 | b | earlier | Juho |
                """, StandardCharsets.UTF_8);

        var result = new DecisionLog(file).record("O28", "b", "because", "Juho", LocalDate.of(2026, 12, 8));
        assertTrue(result.ok(), result.message());
        assertTrue(Files.readString(file).contains("| 2026-12-08 | O28 | b | because | Juho |"));
    }

    private Path fixture() throws Exception {
        Path dir = Files.createTempDirectory("decision-log");
        Path file = dir.resolve("FEATURES.md");
        Files.writeString(file, DOC, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void movesTheRowFromTheQueueIntoTheLog() throws Exception {
        Path file = fixture();
        DecisionLog log = new DecisionLog(file);

        DecisionLog.Result r = log.record("O28", "a — paikallinen", "linjassa", "Juho", LocalDate.of(2026, 12, 5));

        assertTrue(r.ok(), r.message());
        assertFalse(r.already(), "first write is not a repeat");
        String text = Files.readString(file, StandardCharsets.UTF_8);
        assertFalse(text.contains("| O28 | the voice"), "the row left the queue");
        assertTrue(text.contains("| O29 | a second row"), "the other row stayed");
        assertTrue(text.contains("| 2026-12-05 | O28 | a — paikallinen | linjassa | Juho |"),
                "the log line is exact: " + text);
        assertTrue(text.indexOf("2026-12-05") < text.indexOf("Settled 2026-12-01"),
                "new rows land inside the table, before the trailing prose");
    }

    @Test
    void aRetryOnTheSameDayChangesNothing() throws Exception {
        Path file = fixture();
        DecisionLog log = new DecisionLog(file);
        log.record("O28", "a — paikallinen", "linjassa", "Juho", LocalDate.of(2026, 12, 5));
        byte[] after = Files.readAllBytes(file);

        DecisionLog.Result again = log.record("O28", "a — paikallinen", "linjassa", "Juho",
                LocalDate.of(2026, 12, 5));

        assertTrue(again.ok());
        assertTrue(again.already(), "a retry is reported, not repeated");
        assertEquals(new String(after, StandardCharsets.UTF_8),
                Files.readString(file, StandardCharsets.UTF_8), "the file is byte-identical");
    }

    @Test
    void refusesAnUnknownDecisionAndTouchesNothing() throws Exception {
        Path file = fixture();
        String before = Files.readString(file, StandardCharsets.UTF_8);

        DecisionLog.Result r = new DecisionLog(file)
                .record("O99", "a", "x", "Juho", LocalDate.of(2026, 12, 5));

        assertFalse(r.ok());
        assertTrue(r.message().contains("unknown decision"), r.message());
        assertEquals(before, Files.readString(file, StandardCharsets.UTF_8));
    }

    @Test
    void refusesAFileWithoutTheSections() throws Exception {
        Path dir = Files.createTempDirectory("decision-log-bad");
        Path file = dir.resolve("FEATURES.md");
        Files.writeString(file, "# muistiinpanoja\n", StandardCharsets.UTF_8);

        DecisionLog.Result r = new DecisionLog(file).record("O1", "a", "x", "Juho", LocalDate.now());

        assertFalse(r.ok());
        assertTrue(r.message().contains("§10"), r.message());
    }
}
