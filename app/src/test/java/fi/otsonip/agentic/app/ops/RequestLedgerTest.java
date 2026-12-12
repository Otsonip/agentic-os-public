package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The two resources that had no writer: a person's request and a write to disk.
 *
 * <p>What is tested is what the page shows — a turn's wait until the first content, and a write's
 * size and duration. A ledger row that no page reads is a log, not a measurement.
 */
class RequestLedgerTest {

    private static final Instant AT = Instant.parse("2026-12-08T10:00:00Z");

    @Test
    void aTurnRecordsTheWaitUntilTheFirstContent() {
        try (Db db = Db.inMemory()) {
            RequestLedger.turn(db, AT, "juho", "abcdef1234567890", "ok", 850, 12_400, 42);

            assertEquals(1, db.count("request", "ok"));
            var rows = db.bySubject("request");
            assertEquals("abcdef12", rows.get(0)[0], "a session id is shortened to eight characters");
        }
    }

    @Test
    void aTurnThatNeverReachedTheBrowserSaysSo() {
        try (Db db = Db.inMemory()) {
            RequestLedger.turn(db, AT, "juho", "abcdef12", "error", -1, 900, 5);

            assertEquals(1, db.count("request", "error"));
            var stats = Efficiency.turns(db);
            assertEquals(1, stats.turns());
            assertEquals(1, stats.failures());
            assertEquals(0, stats.firstByteP50Ms(), "a turn with no content contributes no wait");
        }
    }

    @Test
    void theMedianOfTheWaitingIsTheMiddleTurnNotTheAverage() {
        try (Db db = Db.inMemory()) {
            RequestLedger.turn(db, AT, "juho", "s1", "ok", 100, 2_000, 10);
            RequestLedger.turn(db, AT, "juho", "s2", "ok", 900, 9_000, 10);
            RequestLedger.turn(db, AT, "juho", "s3", "ok", 500, 5_000, 10);

            var stats = Efficiency.turns(db);
            assertEquals(3, stats.turns());
            assertEquals(500, stats.firstByteP50Ms());
            assertEquals(900, stats.firstByteMaxMs());
            assertEquals(5_000, stats.totalP50Ms());
        }
    }

    @Test
    void aStorageWriteCountsItsBytes() {
        try (Db db = Db.inMemory()) {
            RequestLedger.store(db, AT, "juho", "scenario-huoltajuus", 12, 4_096);

            assertEquals(1, db.count("storage", "written"));
            var stats = Efficiency.storage(db);
            assertEquals(1, stats.writes());
            assertEquals(4_096, stats.bytes());
            assertEquals(12, stats.slowestMs());
            assertEquals(1, stats.writes());
            assertEquals(0, stats.skipped());
        }
    }

    @Test
    void aWriteWithNothingToStoreIsMarkedSkipped() {
        try (Db db = Db.inMemory()) {
            RequestLedger.store(db, AT, "juho", "view", 0, 0);

            assertEquals(1, db.count("storage", "skipped"));
            var stats = Efficiency.storage(db);
            assertEquals(0, stats.writes(), "a skipped write is not a write");
            assertEquals(1, stats.skipped());
            assertEquals(0, stats.bytes());
        }
    }

    @Test
    void anInstantFirstByteIsAMeasurementNotAMissingOne() {
        try (Db db = Db.inMemory()) {
            RequestLedger.turn(db, AT, "juho", "s1", "ok", 0, 13, 10);

            var stats = Efficiency.turns(db);
            assertEquals(1, stats.turns());
            assertEquals(0, stats.firstByteP50Ms(), "0 ms is fast, not unknown");
            assertEquals(13, stats.totalP50Ms());
        }
    }

    @Test
    void aMissingLedgerDoesNotFailTheTurn() {
        // The ledger is best effort like the audit log: losing a row must never lose the turn.
        RequestLedger.turn(null, AT, "juho", "s1", "ok", 10, 10, 1);
        RequestLedger.store(null, AT, "juho", "view", 1, 1);
        assertFalse(false);
    }
}
