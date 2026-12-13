package fi.otsonip.agentic.core.memory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DT5: a new session can ask where the last one stopped, and the answer survives a restart.
 */
class ThreadStoreTest {

    @TempDir
    Path dir;

    private ThreadStore store() {
        return new ThreadStore(dir.resolve("memory"));
    }

    @Test
    void thePreviousSessionIsNotTheOneYouAreIn() {
        ThreadStore store = store();
        store.append("juho", "s1", "user", "let us build the approval card");
        store.append("juho", "s1", "assistant", "done");
        store.append("juho", "s2", "user", "let us continue");

        var previous = store.previous("juho", "s2").orElseThrow();

        assertEquals("s1", previous.id());
        assertEquals("let us build the approval card", previous.topic());
        assertEquals(List.of("let us build the approval card", "done"),
                previous.turns().stream().map(ThreadStore.Turn::text).toList());
    }

    @Test
    void memorySurvivesARestart() {
        ThreadStore before = store();
        before.append("juho", "s1", "user", "monte carlo -ajot");
        before.append("juho", "s1", "assistant", "kolme skenaariota");

        ThreadStore after = store();

        var previous = after.previous("juho", "s2").orElseThrow();
        assertEquals("monte carlo -ajot", previous.topic());
        assertEquals(2, previous.turns().size(), "the tail is on disk, not in the JVM");
    }

    @Test
    void theTailIsBoundedAndSaysSoByWhatItKeeps() {
        ThreadStore store = store();
        for (int i = 1; i <= ThreadStore.TAIL + 5; i++) {
            store.append("juho", "s1", "user", "viesti " + i);
        }

        var previous = store.previous("juho", "s2").orElseThrow();

        assertEquals(ThreadStore.TAIL, previous.turns().size());
        assertEquals("viesti " + (ThreadStore.TAIL + 5),
                previous.turns().get(previous.turns().size() - 1).text(), "the newest turn is kept");
        assertEquals("viesti 6", previous.turns().get(0).text(), "and the oldest kept is the tail's first");
        assertEquals("viesti 1", previous.topic(), "the topic is still the beginning of the thread");
    }

    @Test
    void aUserWithNoHistoryGetsNothingRatherThanAnEmptySession() {
        ThreadStore store = store();

        assertTrue(store.previous("uusi", "s1").isEmpty());
        assertEquals(List.of(), store.all("uusi"));
    }

    @Test
    void sessionsArePerUserAndOrderedNewestFirst() {
        ThreadStore store = store();
        store.append("a", "s1", "user", "a:n asia");
        store.append("b", "s1", "user", "b:n asia");
        store.append("a", "s2", "user", "a:n toinen");

        assertEquals(2, store.all("a").size());
        assertEquals("a:n toinen", store.all("a").get(0).topic(), "newest first");
        assertEquals("b:n asia", store.all("b").get(0).topic(), "and users do not see each other");
    }

    @Test
    void aHostileUserNameStaysAFileName() {
        ThreadStore store = store();
        store.append("../../etc/passwd", "s1", "user", "yritys");

        assertTrue(store.previous("../../etc/passwd", "s2").isPresent(),
                "the same (sanitised) key finds it again");
        try (var files = java.nio.file.Files.list(dir.resolve("memory"))) {
            assertTrue(files.allMatch(p -> p.getFileName().toString().endsWith(".json")));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }
}
