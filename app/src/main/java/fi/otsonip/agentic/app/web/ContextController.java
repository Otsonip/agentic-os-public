package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.ops.ContextTelemetry;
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
 * "How did the context behave?" — one page and one endpoint, both read-only.
 *
 * <p>The answer has to be checkable after the fact, because the two claims it supports (a bounded
 * conversation, and a model that can change between turns) are otherwise invisible: with only the chat
 * transcript you cannot tell whether compaction ever ran, how close a prompt came to the budget, or
 * which model answered turn seven.
 */
@Controller
public class ContextController {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
            .withZone(ZoneOffset.UTC);

    private final ContextTelemetry telemetry;

    public ContextController(@Value("${agentic.data-dir:./data}") String dataDir) {
        this.telemetry = new ContextTelemetry(Path.of(dataDir));
    }

    @GetMapping("/context")
    public String page(@RequestParam(name = "limit", defaultValue = "100") int limit, Model model) {
        List<ContextTelemetry.Call> calls = telemetry.recent(clamp(limit));
        ContextTelemetry.Summary summary = telemetry.summarise(telemetry.all());

        List<Map<String, Object>> rows = new ArrayList<>();
        for (ContextTelemetry.Call c : calls) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("when", c.ts() == null ? "—" : WHEN.format(c.ts()));
            r.put("session", c.session());
            r.put("model", c.model());
            r.put("prompt", c.promptTokens());
            r.put("budget", c.budgetTokens());
            r.put("percent", c.budgetTokens() > 0 ? Math.round(100.0 * c.promptTokens() / c.budgetTokens()) : 0);
            r.put("messages", c.messagesIn() + " → " + c.messagesOut());
            r.put("compacted", c.compacted());
            r.put("digest", c.digestChars());
            r.put("ms", c.ms());
            rows.add(r);
        }
        model.addAttribute("rows", rows);
        // Label:value rather than sentences: "1 sessions" is the kind of grammar a dashboard should
        // never produce, and a plural-aware message per language is more machinery than this needs.
        model.addAttribute("tally", java.util.Map.of(
                "calls", summary.calls(), "sessions", summary.sessions(),
                "compacted", summary.compacted(), "max", summary.maxPromptTokens(),
                "avg", summary.avgPromptTokens()));
        model.addAttribute("byModel", summary.byModel());
        model.addAttribute("budget", calls.isEmpty() ? 0 : calls.get(0).budgetTokens());
        model.addAttribute("active", "context");
        return "context";
    }

    @GetMapping("/api/context")
    @ResponseBody
    public Map<String, Object> api(@RequestParam(name = "limit", defaultValue = "100") int limit) {
        List<ContextTelemetry.Call> calls = telemetry.recent(clamp(limit));
        ContextTelemetry.Summary s = telemetry.summarise(telemetry.all());
        List<Map<String, Object>> items = new ArrayList<>();
        for (ContextTelemetry.Call c : calls) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("ts", c.ts() == null ? null : c.ts().toString());
            r.put("session", c.session());
            r.put("model", c.model());
            r.put("budgetTokens", c.budgetTokens());
            r.put("promptTokens", c.promptTokens());
            r.put("messagesIn", c.messagesIn());
            r.put("messagesOut", c.messagesOut());
            r.put("compacted", c.compacted());
            r.put("digestChars", c.digestChars());
            r.put("ms", c.ms());
            items.add(r);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("count", items.size());
        out.put("summary", Map.of("calls", s.calls(), "compacted", s.compacted(), "sessions", s.sessions(),
                "maxPromptTokens", s.maxPromptTokens(), "avgPromptTokens", s.avgPromptTokens(),
                "byModel", s.byModel()));
        return out;
    }

    private static int clamp(int limit) {
        return Math.max(1, Math.min(500, limit));
    }
}
