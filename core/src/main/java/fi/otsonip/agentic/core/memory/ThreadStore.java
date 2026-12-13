package fi.otsonip.agentic.core.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * DT5: what happened last time, kept on disk instead of in the browser.
 *
 * <p>A session is a list of turns with a start time and a topic (the first thing that was asked).
 * The store's only interesting question is {@link #previous}: the newest session that is not the one
 * you are in — because "where did we leave off" is meaningless if the answer is "here, three
 * messages ago".
 *
 * <p>Turns are trimmed to the last {@link #TAIL} per session. A twin that replays a whole evening
 * spends the context budget remembering its own small talk; a tail plus the topic is enough to
 * continue a thought, and it is honest about being a tail.
 */
public final class ThreadStore implements Memory {

    private static final Logger log = LoggerFactory.getLogger(ThreadStore.class);

    /** How many turns of a session are worth carrying across the boundary. */
    public static final int TAIL = 12;

    public record Turn(String role, String text, Instant at) {
    }

    public record Session(String id, Instant startedAt, String topic, List<Turn> turns) {
    }

    private final Path dir;
    private final ObjectMapper mapper = new ObjectMapper();

    public ThreadStore(Path dir) {
        this.dir = dir;
    }

    @Override
    public synchronized void append(String user, String sessionId, String role, String text) {
        if (user == null || sessionId == null || text == null || text.isBlank()) {
            return;
        }
        List<Session> sessions = read(user);
        int index = indexOf(sessions, sessionId);
        Session session;
        if (index < 0) {
            session = new Session(sessionId, Instant.now(), role.equals("user") ? text : "", new ArrayList<>());
            sessions.add(session);
        } else {
            session = sessions.get(index);
        }
        List<Turn> turns = new ArrayList<>(session.turns());
        turns.add(new Turn(role, text.length() > 2_000 ? text.substring(0, 2_000) : text, Instant.now()));
        while (turns.size() > TAIL) {
            turns.remove(0);
        }
        Session updated = new Session(session.id(), session.startedAt(),
                session.topic().isBlank() && role.equals("user") ? text : session.topic(), turns);
        if (index < 0) {
            sessions.set(sessions.size() - 1, updated);
        } else {
            sessions.set(index, updated);
        }
        write(user, sessions);
    }

    /** The newest session that is not {@code currentId}: where the twin left off before now. */
    @Override
    public synchronized java.util.Optional<Session> previous(String user, String currentId) {
        Session best = null;
        for (Session s : read(user)) {
            if (s.id().equals(currentId) || s.turns().isEmpty()) {
                continue;
            }
            if (best == null || s.startedAt().isAfter(best.startedAt())) {
                best = s;
            }
        }
        return java.util.Optional.ofNullable(best);
    }

    /** Every session, newest first — the raw material for "we talked about X last week". */
    @Override
    public synchronized List<Session> all(String user) {
        List<Session> sessions = read(user);
        sessions.sort((a, b) -> b.startedAt().compareTo(a.startedAt()));
        return sessions;
    }

    // ---- storage ------------------------------------------------------------------------------

    private int indexOf(List<Session> sessions, String id) {
        for (int i = 0; i < sessions.size(); i++) {
            if (sessions.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    private Path fileOf(String user) {
        String safe = user == null ? "anonymous" : user.replaceAll("[^A-Za-z0-9._@-]", "_");
        return dir.resolve(safe + ".json");
    }

    private List<Session> read(String user) {
        List<Session> out = new ArrayList<>();
        Path file = fileOf(user);
        if (!Files.exists(file)) {
            return out;
        }
        try {
            var root = mapper.readTree(file.toFile());
            var rows = root.path("sessions");
            for (var row : rows) {
                List<Turn> turns = new ArrayList<>();
                for (var t : row.path("turns")) {
                    turns.add(new Turn(t.path("role").asText(""),
                            t.path("text").asText(""),
                            Instant.parse(t.path("at").asText(Instant.now().toString()))));
                }
                out.add(new Session(row.path("id").asText(""),
                        Instant.parse(row.path("startedAt").asText(Instant.now().toString())),
                        row.path("topic").asText(""), turns));
            }
        } catch (IOException | RuntimeException e) {
            // An unreadable memory is a memory of nothing, which is the safe direction to fail in.
            log.error("thread memory could not be read ({}): {}", file, e.toString());
            return new ArrayList<>();
        }
        return out;
    }

    private void write(String user, List<Session> sessions) {
        Path file = fileOf(user);
        ObjectNode root = mapper.createObjectNode();
        ArrayNode rows = root.putArray("sessions");
        for (Session s : sessions) {
            ObjectNode row = rows.addObject();
            row.put("id", s.id());
            row.put("startedAt", s.startedAt().toString());
            row.put("topic", s.topic());
            ArrayNode ts = row.putArray("turns");
            for (Turn t : s.turns()) {
                ObjectNode tn = ts.addObject();
                tn.put("role", t.role());
                tn.put("text", t.text());
                tn.put("at", t.at().toString());
            }
        }
        try {
            Files.createDirectories(dir);
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            mapper.writeValue(tmp.toFile(), root);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomic) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            log.error("thread memory could not be written ({}): {}", file, e.toString());
        }
    }
}
