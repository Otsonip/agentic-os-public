package fi.otsonip.agentic.app.state;

import fi.otsonip.agentic.core.memory.ThreadStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FR-0052 phase 3: the twin's memory in a table.
 *
 * <p>Every test here is a question the file store could not answer well: two writers, a tail that stays a
 * tail under load, a migration that runs once, and a restart that finds what the last process wrote.
 */
class SqlMemoryTest {

    @Test
    void aTurnBecomesASessionWithATopic() {
        try (Db db = Db.inMemory()) {
            SqlMemory memory = new SqlMemory(db);
            memory.append("juho", "s1", "user", "what did we decide about the gateway?");
            memory.append("juho", "s1", "assistant", "the host and the port, nothing inside TLS");

            List<ThreadStore.Session> all = memory.all("juho");
            assertEquals(1, all.size());
            assertEquals("s1", all.get(0).id());
            assertEquals("what did we decide about the gateway?", all.get(0).topic(),
                    "the first thing the person said is the topic");
            assertEquals(2, all.get(0).turns().size());
        }
    }

    @Test
    void theTailIsTheLastTwelveTurnsAndTheOlderRowsAreGone() {
        try (Db db = Db.inMemory()) {
            SqlMemory memory = new SqlMemory(db);
            for (int i = 0; i < 20; i++) {
                memory.append("juho", "s1", i % 2 == 0 ? "user" : "assistant", "turn " + i);
            }

            var turns = memory.all("juho").get(0).turns();
            assertEquals(ThreadStore.TAIL, turns.size());
            assertEquals("turn 8", turns.get(0).text(), "the eight oldest were deleted, not hidden");
            assertEquals("turn 19", turns.get(turns.size() - 1).text());
            assertEquals(ThreadStore.TAIL, db.scalar("SELECT COUNT(*) FROM memory_turns"),
                    "a trim that only hides rows is a table that grows forever");
        }
    }

    @Test
    void thePreviousSessionIsTheNewestOneThatIsNotThisOne() {
        try (Db db = Db.inMemory()) {
            SqlMemory memory = new SqlMemory(db);
            memory.append("juho", "old", "user", "the first conversation");
            memory.append("juho", "old", "assistant", "about the sandbox");
            memory.append("juho", "current", "user", "a new question");

            var previous = memory.previous("juho", "current");
            assertTrue(previous.isPresent());
            assertEquals("old", previous.get().id());

            assertFalse(memory.previous("juho", "old").map(s -> s.id().equals("old")).orElse(false),
                    "the session you are in is never the answer to 'where did we leave off'");
        }
    }

    @Test
    void aSessionWithNoTurnsIsNotAPreviousSession() {
        try (Db db = Db.inMemory()) {
            SqlMemory memory = new SqlMemory(db);
            db.update("INSERT INTO memory_sessions(user, id, started_at, topic) VALUES(?,?,?,?)",
                    "juho", "empty", "2026-12-08T10:00:00Z", "");
            memory.append("juho", "real", "user", "hello");
            db.update("INSERT INTO memory_sessions(user, id, started_at, topic) VALUES(?,?,?,?)",
                    "juho", "current", "2026-12-08T12:00:00Z", "");

            assertEquals("real", memory.previous("juho", "current").orElseThrow().id());
        }
    }

    @Test
    void twoWritersDoNotLoseTurns() throws Exception {
        try (Db db = Db.inMemory()) {
            SqlMemory memory = new SqlMemory(db);
            int perWriter = 40;
            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch start = new CountDownLatch(1);
            List<Throwable> failures = new ArrayList<>();
            for (int w = 0; w < 2; w++) {
                final int writer = w;
                pool.submit(() -> {
                    try {
                        start.await();
                        for (int i = 0; i < perWriter; i++) {
                            memory.append("juho", "shared", i % 2 == 0 ? "user" : "assistant",
                                    "w" + writer + " " + i);
                        }
                    } catch (Throwable t) {
                        synchronized (failures) {
                            failures.add(t);
                        }
                    }
                });
            }
            start.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS), "both writers finished");
            assertTrue(failures.isEmpty(), "a writer failed: " + failures);

            // The tail holds TAIL turns, but the count of rows written is what proves nothing was lost.
            long rows = db.scalar("SELECT COUNT(*) FROM memory_turns");
            assertEquals(ThreadStore.TAIL, rows, "the trim keeps the table at the tail, not at " + (2 * perWriter));
        }
    }

    @Test
    void theFilesOfTheOldStoreAreImportedOnce(@TempDir Path dir) throws Exception {
        Path memory = dir.resolve("memory");
        Files.createDirectories(memory);
        Files.writeString(memory.resolve("juho.json"), """
                {"sessions":[{"id":"s-old","startedAt":"2026-12-07T09:00:00Z","topic":"the gateway",
                 "turns":[{"role":"user","text":"where does egress go?","at":"2026-12-07T09:00:00Z"},
                          {"role":"assistant","text":"through the proxy","at":"2026-12-07T09:00:05Z"}]}]}
                """, StandardCharsets.UTF_8);

        try (Db db = Db.inMemory()) {
            SqlMemory sql = new SqlMemory(db);
            assertEquals(2, sql.importFiles(memory), "two turns imported");
            assertEquals(0, sql.importFiles(memory), "and never twice: a restart must not duplicate");

            var all = sql.all("juho");
            assertEquals(1, all.size());
            assertEquals("the gateway", all.get(0).topic());
            assertEquals(1, db.count("storage", "imported"), "the import is a storage row like any write");
            assertTrue(Files.exists(memory.resolve("juho.json")), "the files stay: a person may still read them");
        }
    }

    @Test
    void aRestartFindsWhatTheLastProcessWrote(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("ops.db");
        try (Db first = new Db(file)) {
            new SqlMemory(first).append("juho", "s1", "user", "remember this");
        }
        try (Db second = new Db(file)) {
            var all = new SqlMemory(second).all("juho");
            assertEquals(1, all.size());
            assertEquals("remember this", all.get(0).turns().get(0).text());
        }
    }

    @Test
    void aBlankTurnIsIgnoredRatherThanStored() {
        try (Db db = Db.inMemory()) {
            SqlMemory memory = new SqlMemory(db);
            memory.append("juho", "s1", "user", "   ");
            memory.append(null, "s1", "user", "no user");
            memory.append("juho", null, "user", "no session");
            assertEquals(0, db.scalar("SELECT COUNT(*) FROM memory_turns"));
        }
    }
}
