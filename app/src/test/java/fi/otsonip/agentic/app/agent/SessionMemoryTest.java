package fi.otsonip.agentic.app.agent;

import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.memory.ThreadStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The restart gap: the transcript was on disk, but the model started from nothing. These tests pin what a
 * new session may inherit — a bounded tail, the person's own words, and an explicit note that it is a
 * transcript rather than memory.
 */
class SessionMemoryTest {

    private static ThreadStore store(Path dir) {
        return new ThreadStore(dir.resolve("memory"));
    }

    @Test
    void aNewSessionInheritsTheLastMessagesOfThePreviousOne(@TempDir Path dir) {
        ThreadStore store = store(dir);
        store.append("juho", "old-1", "user", "make me a view of production");
        store.append("juho", "old-1", "assistant", "Done: three cards and a timeline.");
        store.append("juho", "old-1", "user", "add criticality to it");

        List<Llm.Message> carried = SessionMemory.rehydrate(store, "juho", "new-1", SessionMemory.MAX_TURNS);

        assertEquals(4, carried.size(), "one note plus three turns");
        assertTrue(carried.get(0).content().contains("[previous session]"), carried.get(0).content());
        assertTrue(carried.get(1).content().contains("make me a view of production"));
        assertEquals("assistant", carried.get(2).role());
        assertTrue(carried.get(3).content().contains("criticality"));
    }

    @Test
    void theInheritanceIsBounded(@TempDir Path dir) {
        ThreadStore store = store(dir);
        for (int i = 0; i < 20; i++) {
            store.append("juho", "old-1", i % 2 == 0 ? "user" : "assistant", "viesti " + i);
        }
        List<Llm.Message> carried = SessionMemory.rehydrate(store, "juho", "new-1", 8);

        assertEquals(9, carried.size(), "note + 8");
        assertTrue(carried.get(1).content().contains("viesti 12"), "the oldest kept is the 13th message");
        assertTrue(carried.get(8).content().contains("viesti 19"));
    }

    @Test
    void anotherPersonSeesNothing(@TempDir Path dir) {
        ThreadStore store = store(dir);
        store.append("juho", "old-1", "user", "salainen");
        assertTrue(SessionMemory.rehydrate(store, "matti", "new-1", 8).isEmpty());
    }

    @Test
    void noTranscriptAndNoStoreBothMeanAnEmptyStart(@TempDir Path dir) {
        assertTrue(SessionMemory.rehydrate(store(dir), "juho", "new-1", 8).isEmpty());
        assertTrue(SessionMemory.rehydrate(null, "juho", "new-1", 8).isEmpty());
    }

    @Test
    void blankTurnsAreSkippedRatherThanSentAsEmptyMessages(@TempDir Path dir) {
        ThreadStore store = store(dir);
        store.append("juho", "old-1", "user", "  ");
        store.append("juho", "old-1", "user", "oikea viesti");
        List<Llm.Message> carried = SessionMemory.rehydrate(store, "juho", "new-1", 8);
        assertEquals(2, carried.size(), "note + the one non-blank turn");
    }
}
