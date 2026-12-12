package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.auth.CurrentUser;
import fi.otsonip.agentic.app.ops.ContextTelemetry;
import fi.otsonip.agentic.app.ops.SessionIndex;
import fi.otsonip.agentic.core.memory.ThreadStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * "What did we do last time, and how did it go?" — a list of the person's conversations, and one of them
 * opened: the transcript beside the model calls that produced it.
 */
@Controller
public class SessionsController {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneOffset.UTC);

    private final SessionIndex index;
    private final CurrentUser currentUser;

    public SessionsController(@Value("${agentic.data-dir:./data}") String dataDir, CurrentUser currentUser) {
        this.index = new SessionIndex(new ThreadStore(Path.of(dataDir, "memory")),
                new ContextTelemetry(Path.of(dataDir)));
        this.currentUser = currentUser;
    }

    @GetMapping("/sessions")
    public String page(@RequestParam(name = "id", required = false) String id, Model model) {
        String user = currentUser.username();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (SessionIndex.Row r : index.forUser(user)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", r.id());
            row.put("short", r.id().length() > 12 ? r.id().substring(0, 12) : r.id());
            row.put("when", r.startedAt().isBlank() ? "—" : WHEN.format(java.time.Instant.parse(r.startedAt())));
            row.put("turns", r.turns());
            row.put("ask", r.firstAsk());
            row.put("calls", r.calls());
            row.put("compacted", r.compacted());
            row.put("models", String.join(", ", r.models()));
            rows.add(row);
        }
        model.addAttribute("rows", rows);
        model.addAttribute("summary", rows.size() + " sessions");
        model.addAttribute("active", "sessions");

        if (id != null && !id.isBlank()) {
            List<Map<String, Object>> turns = new ArrayList<>();
            for (ThreadStore.Turn t : index.transcript(user, id)) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("role", t.role());
                row.put("text", t.text());
                row.put("when", t.at() == null ? "" : WHEN.format(t.at()));
                turns.add(row);
            }
            List<Map<String, Object>> calls = new ArrayList<>();
            for (ContextTelemetry.Call c : index.calls(id)) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("when", c.ts() == null ? "—" : WHEN.format(c.ts()));
                row.put("model", c.model());
                row.put("prompt", c.promptTokens());
                row.put("budget", c.budgetTokens());
                row.put("compacted", c.compacted());
                row.put("ms", c.ms());
                calls.add(row);
            }
            model.addAttribute("openId", id);
            model.addAttribute("turns", turns);
            model.addAttribute("calls", calls);
        }
        return "sessions";
    }

    @GetMapping("/api/sessions")
    @ResponseBody
    public Map<String, Object> api() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (SessionIndex.Row r : index.forUser(currentUser.username())) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", r.id());
            row.put("startedAt", r.startedAt());
            row.put("turns", r.turns());
            row.put("topic", r.topic());
            row.put("calls", r.calls());
            row.put("compacted", r.compacted());
            row.put("maxPromptTokens", r.maxPromptTokens());
            row.put("models", r.models());
            row.put("firstAsk", r.firstAsk());
            items.add(row);
        }
        return Map.of("items", items, "count", items.size());
    }
}
