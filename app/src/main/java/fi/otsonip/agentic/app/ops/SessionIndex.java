package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.core.memory.ThreadStore;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * One row per conversation: what was said, and — joined from the context log — what it cost and which
 * model answered.
 *
 * <p>Two files already hold the two halves and neither can answer the question alone: `data/memory/`
 * knows the transcript but nothing about the model or the budget, and `data/context.log` knows every call
 * but not what the conversation was about. This join is the only place that says "this session ran on
 * these models, compacted this often, and here is what was asked".
 *
 * <p>Read-only, and honest about a gap: a session with no context lines (a session from before the
 * telemetry existed) is shown with zeros rather than hidden.
 */
public final class SessionIndex {

    /** A conversation, as a list row. */
    public record Row(String id, String startedAt, int turns, String topic, int calls, int compacted,
                      int maxPromptTokens, List<String> models, String firstAsk) {
    }

    private final ThreadStore memory;
    private final ContextTelemetry telemetry;

    public SessionIndex(ThreadStore memory, ContextTelemetry telemetry) {
        this.memory = memory;
        this.telemetry = telemetry;
    }

    public List<Row> forUser(String user) {
        if (memory == null || user == null || user.isBlank()) {
            return List.of();
        }
        Map<String, List<ContextTelemetry.Call>> bySession = bySession();
        List<Row> rows = new ArrayList<>();
        for (ThreadStore.Session s : memory.all(user)) {
            List<ContextTelemetry.Call> calls = bySession.getOrDefault(s.id(), List.of());
            int compacted = 0;
            int max = 0;
            LinkedHashSet<String> models = new LinkedHashSet<>();
            for (ContextTelemetry.Call c : calls) {
                if (c.compacted()) {
                    compacted++;
                }
                max = Math.max(max, c.promptTokens());
                if (c.model() != null && !c.model().isBlank()) {
                    models.add(c.model());
                }
            }
            rows.add(new Row(s.id(), s.startedAt() == null ? "" : s.startedAt().toString(),
                    s.turns().size(), s.topic() == null ? "" : s.topic(), calls.size(), compacted, max,
                    new ArrayList<>(models), firstAsk(s)));
        }
        return rows;
    }

    /** The full transcript of one session, newest turn last. */
    public List<ThreadStore.Turn> transcript(String user, String sessionId) {
        if (memory == null || user == null || sessionId == null) {
            return List.of();
        }
        for (ThreadStore.Session s : memory.all(user)) {
            if (s.id().equals(sessionId)) {
                return s.turns();
            }
        }
        return List.of();
    }

    /** The model calls of one session, oldest first — the order they happened in. */
    public List<ContextTelemetry.Call> calls(String sessionId) {
        List<ContextTelemetry.Call> out = new ArrayList<>();
        for (ContextTelemetry.Call c : bySession().getOrDefault(sessionId, List.of())) {
            out.add(c);
        }
        java.util.Collections.reverse(out);
        return out;
    }

    private Map<String, List<ContextTelemetry.Call>> bySession() {
        Map<String, List<ContextTelemetry.Call>> map = new LinkedHashMap<>();
        if (telemetry == null) {
            return map;
        }
        for (ContextTelemetry.Call c : telemetry.all()) {
            map.computeIfAbsent(c.session(), k -> new ArrayList<>()).add(c);
        }
        return map;
    }

    private static String firstAsk(ThreadStore.Session s) {
        for (ThreadStore.Turn t : s.turns()) {
            if ("user".equalsIgnoreCase(t.role()) && t.text() != null && !t.text().isBlank()) {
                String text = t.text().strip();
                return text.length() > 90 ? text.substring(0, 90) + "…" : text;
            }
        }
        return "";
    }
}
