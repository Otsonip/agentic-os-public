package fi.otsonip.agentic.app.state;

import fi.otsonip.agentic.core.memory.Memory;
import fi.otsonip.agentic.core.memory.ThreadStore;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * FR-0052 phase 3: the twin's memory in a table instead of a file per user.
 *
 * <p>The contract is {@link Memory} and it is the same three questions as before, so nothing above this class
 * changes when the storage does. What changes is what the storage can answer:
 *
 * <ul>
 *   <li><b>Two writers</b> — a turn from the agent loop and a turn from a second tab no longer race on a file
 *       that is read, edited and rewritten whole. Each append is one row.</li>
 *   <li><b>A query</b> — "sessions that mention this word" is an index lookup, not a scan of every file.</li>
 *   <li><b>A tail that stays a tail</b> — the trim is a DELETE of the oldest rows, not a rewrite of a list.</li>
 * </ul>
 *
 * <p>What it deliberately does <b>not</b> do: full-text search with ranking (SQLite's FTS5 would need a
 * different build), embeddings, or a schema for something nobody has asked yet. The tool that searches memory
 * still reads {@link #all} and matches in memory, and that is honest about being a scan.
 */
public final class SqlMemory implements Memory {

    private final Db db;

    public SqlMemory(Db db) {
        this.db = db;
    }

    @Override
    public void append(String user, String sessionId, String role, String text) {
        if (user == null || sessionId == null || text == null || text.isBlank()) {
            return;
        }
        String at = Instant.now().toString();
        String body = text.length() > 2_000 ? text.substring(0, 2_000) : text;
        synchronized (this) {
            // The session row exists before the turn does: a turn without a session has no order.
            db.update("INSERT OR IGNORE INTO memory_sessions(user, id, started_at, topic) VALUES(?,?,?,?)",
                    user, sessionId, at, role.equals("user") ? body : "");
            if (role.equals("user")) {
                db.update("UPDATE memory_sessions SET topic = ? WHERE user = ? AND id = ? AND topic = ''",
                        body, user, sessionId);
            }
            db.update("INSERT INTO memory_turns(user, session_id, at, role, text) VALUES(?,?,?,?,?)",
                    user, sessionId, at, role, body);
            // Keep the last TAIL turns per session, exactly like the file store did.
            db.update("DELETE FROM memory_turns WHERE user = ? AND session_id = ? AND id NOT IN ("
                    + "SELECT id FROM memory_turns WHERE user = ? AND session_id = ? "
                    + "ORDER BY id DESC LIMIT ?)", user, sessionId, user, sessionId, ThreadStore.TAIL);
        }
    }

    @Override
    public Optional<ThreadStore.Session> previous(String user, String currentId) {
        if (user == null) {
            return Optional.empty();
        }
        for (Object[] row : db.rows("SELECT id, started_at, topic FROM memory_sessions "
                + "WHERE user = ? AND id <> ? AND EXISTS (SELECT 1 FROM memory_turns t "
                + "WHERE t.user = memory_sessions.user AND t.session_id = memory_sessions.id) "
                + "ORDER BY started_at DESC", user, currentId == null ? "" : currentId)) {
            ThreadStore.Session s = load(user, (String) row[0], (String) row[1], (String) row[2]);
            if (!s.turns().isEmpty()) {
                return Optional.of(s);
            }
        }
        return Optional.empty();
    }

    @Override
    public List<ThreadStore.Session> all(String user) {
        List<ThreadStore.Session> out = new ArrayList<>();
        if (user == null) {
            return out;
        }
        for (Object[] row : db.rows("SELECT id, started_at, topic FROM memory_sessions "
                + "WHERE user = ? ORDER BY started_at DESC", user)) {
            out.add(load(user, (String) row[0], (String) row[1], (String) row[2]));
        }
        return out;
    }

    /**
     * Imports the files the previous version wrote, once.
     *
     * <p>Only when the tables are empty and the directory exists: an import that runs every start would
     * overwrite a new turn with an old file, and a migration that cannot be reasoned about is worse than a
     * file left behind. The files are not deleted — a person can look at them.
     */
    public int importFiles(java.nio.file.Path dir) {
        if (dir == null || !java.nio.file.Files.isDirectory(dir)) {
            return 0;
        }
        long existing = db.scalar("SELECT COUNT(*) FROM memory_sessions");
        if (existing > 0) {
            return 0;
        }
        int imported = 0;
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        try (var files = java.nio.file.Files.list(dir)) {
            for (java.nio.file.Path file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                String user = file.getFileName().toString().replaceAll("\\.json$", "");
                var root = mapper.readTree(file.toFile());
                for (var session : root.path("sessions")) {
                    String id = session.path("id").asText("");
                    if (id.isBlank()) {
                        continue;
                    }
                    db.update("INSERT OR IGNORE INTO memory_sessions(user, id, started_at, topic) "
                                    + "VALUES(?,?,?,?)", user, id,
                            session.path("startedAt").asText(Instant.now().toString()),
                            session.path("topic").asText(""));
                    for (var turn : session.path("turns")) {
                        db.update("INSERT INTO memory_turns(user, session_id, at, role, text) "
                                        + "VALUES(?,?,?,?,?)", user, id,
                                turn.path("at").asText(Instant.now().toString()),
                                turn.path("role").asText("user"), turn.path("text").asText(""));
                        imported++;
                    }
                }
                db.update("INSERT OR REPLACE INTO events(ts, kind, actor, subject, outcome, ms, refs, units, "
                                + "reason) VALUES(?,?,?,?,?,?,?,?,?)", Instant.now().toString(), "storage", "migration",
                        user, "imported", 0, "from=memory/*.json", "turns=" + imported, null);
            }
        } catch (java.io.IOException e) {
            // A failed import is not a failed start: the tables are still consistent, just emptier.
            return imported;
        }
        return imported;
    }

    private ThreadStore.Session load(String user, String id, String startedAt, String topic) {
        List<ThreadStore.Turn> turns = new ArrayList<>();
        for (Object[] row : db.rows("SELECT role, text, at FROM memory_turns "
                + "WHERE user = ? AND session_id = ? ORDER BY id", user, id)) {
            turns.add(new ThreadStore.Turn((String) row[0], (String) row[1],
                    Instant.parse((String) row[2])));
        }
        return new ThreadStore.Session(id, Instant.parse(startedAt), topic == null ? "" : topic, turns);
    }

    /** One line for the log: where the memory lives, and how much of it there is. */
    public Map<String, Object> describe() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("store", "sqlite");
        m.put("sessions", db.scalar("SELECT COUNT(*) FROM memory_sessions"));
        m.put("turns", db.scalar("SELECT COUNT(*) FROM memory_turns"));
        return m;
    }
}
