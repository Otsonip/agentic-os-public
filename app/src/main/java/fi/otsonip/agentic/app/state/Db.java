package fi.otsonip.agentic.app.state;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Map;

/**
 * One database, one schema, one place where the shape of the record is written down.
 *
 * <p>The JSON files were right while the system was one user and one process: readable, diffable, and a bad
 * write is visible. They stop being right the moment a question needs counting ("success rate of this tool
 * this week") or two writers race. SQLite is the smallest thing that answers both without a server, and it
 * keeps the deployment a single jar.
 *
 * <p>This class does one job first: the event ledger. Reports, transcripts and sessions move later and one
 * at a time — a migration that rewrites everything at once has no rollback and no evidence.
 */
public final class Db implements AutoCloseable {

    private final Connection connection;

    public Db(Path file) {
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            this.connection = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
            try (Statement st = connection.createStatement()) {
                // WAL: a reader (a page) must not block a writer (the agent loop).
                st.execute("PRAGMA journal_mode=WAL");
                st.execute("PRAGMA busy_timeout=5000");
            }
            migrate();
        } catch (SQLException | java.io.IOException e) {
            throw new IllegalStateException("cannot open the database: " + e.getMessage(), e);
        }
    }

    private Db(Connection connection) {
        this.connection = connection;
        migrate();
    }

    /** In-memory twin for tests: same schema, nothing on disk. */
    public static Db inMemory() {
        try {
            return new Db(DriverManager.getConnection("jdbc:sqlite::memory:"));
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private void migrate() {
        try (Statement st = connection.createStatement()) {
            st.execute("""
                    CREATE TABLE IF NOT EXISTS events (
                        id      INTEGER PRIMARY KEY AUTOINCREMENT,
                        ts      TEXT NOT NULL,
                        kind    TEXT NOT NULL,
                        actor   TEXT,
                        subject TEXT,
                        outcome TEXT,
                        ms      INTEGER,
                        refs    TEXT,
                        units   TEXT,
                        reason  TEXT
                    )""");
            st.execute("CREATE INDEX IF NOT EXISTS events_kind_ts ON events(kind, ts)");
            // FR-0052 phase 3: the twin's memory, which used to be one JSON file per user. A session is a
            // row, a turn is a row, and "the previous session" is an ORDER BY instead of a file scan.
            st.execute("""
                    CREATE TABLE IF NOT EXISTS memory_sessions (
                        user       TEXT NOT NULL,
                        id         TEXT NOT NULL,
                        started_at TEXT NOT NULL,
                        topic      TEXT NOT NULL DEFAULT '',
                        PRIMARY KEY (user, id)
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS memory_turns (
                        id         INTEGER PRIMARY KEY AUTOINCREMENT,
                        user       TEXT NOT NULL,
                        session_id TEXT NOT NULL,
                        at         TEXT NOT NULL,
                        role       TEXT NOT NULL,
                        text       TEXT NOT NULL
                    )""");
            st.execute("CREATE INDEX IF NOT EXISTS memory_turns_session "
                    + "ON memory_turns(user, session_id, at)");
            st.execute("CREATE INDEX IF NOT EXISTS memory_sessions_started "
                    + "ON memory_sessions(user, started_at)");
        } catch (SQLException e) {
            throw new IllegalStateException("migration failed: " + e.getMessage(), e);
        }
    }

    /** Backfill and tests need a timestamp they control; the live path always uses now(). */
    public void eventAt(java.time.Instant ts, String kind, String actor, String subject, String outcome,
                        long ms, Map<String, String> refs, Map<String, ? extends Number> units,
                        String reason) {
        String sql = "INSERT INTO events(ts, kind, actor, subject, outcome, ms, refs, units, reason) "
                + "VALUES(?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, ts.toString());
            ps.setString(2, kind);
            ps.setString(3, actor);
            ps.setString(4, subject);
            ps.setString(5, outcome);
            ps.setLong(6, ms);
            ps.setString(7, flat(refs));
            ps.setString(8, flat(units));
            ps.setString(9, reason);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("could not write the event: " + e.getMessage(), e);
        }
    }

    /** Appends one ledger row. Payloads never go here — a name and numbers are enough to count with. */
    public void event(String kind, String actor, String subject, String outcome, long ms,
                      Map<String, String> refs, Map<String, ? extends Number> units, String reason) {
        String sql = "INSERT INTO events(ts, kind, actor, subject, outcome, ms, refs, units, reason) "
                + "VALUES(?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, Instant.now().toString());
            ps.setString(2, kind);
            ps.setString(3, actor);
            ps.setString(4, subject);
            ps.setString(5, outcome);
            ps.setLong(6, ms);
            ps.setString(7, flat(refs));
            ps.setString(8, flat(units));
            ps.setString(9, reason);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("could not write the event: " + e.getMessage(), e);
        }
    }

    /** Read-only cursor for the reporting side; callers close it via try-with-resources. */
    public java.sql.ResultSet query(String sql) {
        try {
            return connection.createStatement().executeQuery(sql);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A single integer from a read-only query; the reporting side uses this and nothing else. */
    public int scalar(String sql, String... args) {
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setString(i + 1, args[i]);
            }
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** One row per (subject, outcome): what the efficiency view counts without loading every event. */
    public java.util.List<Object[]> bySubject(String kind) {
        java.util.List<Object[]> out = new java.util.ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT subject, outcome, COUNT(*), AVG(ms), MAX(units) FROM events WHERE kind = ? "
                        + "GROUP BY subject, outcome ORDER BY COUNT(*) DESC")) {
            ps.setString(1, kind);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Object[]{rs.getString(1), rs.getString(2), rs.getLong(3),
                            rs.getDouble(4), rs.getString(5)});
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return out;
    }

    /** The question the ledger exists for: how often did this kind of thing end this way? */
    /** One write with parameters. The memory uses it; a string-built INSERT is how a quote becomes a bug. */
    public int update(String sql, Object... params) {
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            return ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("could not write: " + e.getMessage(), e);
        }
    }

    /** A parameterised read: each row as an Object[], in the order of the SELECT. */
    public java.util.List<Object[]> rows(String sql, Object... params) {
        java.util.List<Object[]> out = new java.util.ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (var rs = ps.executeQuery()) {
                int n = rs.getMetaData().getColumnCount();
                while (rs.next()) {
                    Object[] row = new Object[n];
                    for (int i = 0; i < n; i++) {
                        row[i] = rs.getObject(i + 1);
                    }
                    out.add(row);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("could not read: " + e.getMessage(), e);
        }
        return out;
    }

    public long count(String kind, String outcome) {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM events WHERE kind = ? AND outcome = ?")) {
            ps.setString(1, kind);
            ps.setString(2, outcome);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** "k=v k=v": a record, not a payload, and trivial to read in a sqlite shell. */
    private static String flat(Map<String, ?> map) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (var e : map.entrySet()) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    @Override
    public void close() {
        try {
            connection.close();
        } catch (SQLException ignored) {
            // closing a connection that is already gone is not worth a stack trace
        }
    }
}
