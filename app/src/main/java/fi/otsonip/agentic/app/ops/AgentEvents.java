package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.core.agent.AgentRegistry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MC1: the presence snapshot the board listens to.
 *
 * <p>Presence is a function of age, so a snapshot is only true at the instant it is taken. This
 * class exists so that "the same numbers as /api/agents" is one piece of code rather than two that
 * drift, and so a test can watch a TTL pass by moving a clock instead of a thread.
 */
public final class AgentEvents {

    private AgentEvents() {
    }

    public static Map<String, Object> snapshot(AgentRegistry registry) {
        List<Map<String, Object>> rows = new ArrayList<>();
        int live = 0;
        int stale = 0;
        int gone = 0;
        for (AgentRegistry.Agent a : registry.all()) {
            var presence = registry.presence(a.id());
            switch (presence) {
                case LIVE -> live++;
                case STALE -> stale++;
                case GONE -> gone++;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", a.id());
            row.put("area", a.area());
            row.put("owner", a.owner());
            row.put("status", a.status().name().toLowerCase());
            row.put("task", a.task());
            row.put("presence", presence.name().toLowerCase());
            row.put("ageMs", registry.ageMillis(a.id()).orElse(-1L));
            rows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("count", rows.size());
        out.put("live", live);
        out.put("stale", stale);
        out.put("gone", gone);
        out.put("agents", rows);
        return out;
    }

    /** The SSE frame, so the wire format is written once and tested once. */
    public static String frame(AgentRegistry registry) {
        Map<String, Object> snapshot = snapshot(registry);
        StringBuilder json = new StringBuilder("{\"count\":").append(snapshot.get("count"))
                .append(",\"live\":").append(snapshot.get("live"))
                .append(",\"stale\":").append(snapshot.get("stale"))
                .append(",\"gone\":").append(snapshot.get("gone"))
                .append(",\"agents\":[");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) snapshot.get("agents");
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> r = rows.get(i);
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"id\":\"").append(escape(String.valueOf(r.get("id"))))
                    .append("\",\"presence\":\"").append(r.get("presence"))
                    .append("\",\"status\":\"").append(r.get("status"))
                    .append("\",\"ageMs\":").append(r.get("ageMs"))
                    .append(",\"task\":\"").append(escape(String.valueOf(r.get("task")))).append("\"}");
        }
        return json.append("]}").toString();
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }
}
