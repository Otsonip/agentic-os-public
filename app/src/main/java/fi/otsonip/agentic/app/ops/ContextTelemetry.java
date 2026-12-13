package fi.otsonip.agentic.app.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the context looked like on every model call: budget, what was sent, what was dropped, and which
 * model answered.
 *
 * <p>The product claims two things that are invisible without this: "the conversation is bounded" and
 * "older turns are summarised, not silently lost". Both are only arguments until someone can look at the
 * record afterwards — how often compaction ran, how close the prompt came to the budget, and which model
 * each turn used (the model can change between turns, so "the session" does not have one model).
 *
 * <p>One JSON line per call, append-only, written by the loop — the same rule as every other audit here:
 * the component that made the decision writes the line.
 */
public final class ContextTelemetry {

    /** One model call, as it actually happened. */
    public record Call(Instant ts, String session, String user, String agent, String model,
                       int budgetTokens, int promptTokens, int messagesIn, int messagesOut,
                       boolean compacted, int digestChars, long ms) {
    }

    public record Summary(int calls, int compacted, int sessions, int maxPromptTokens,
                          int avgPromptTokens, Map<String, Integer> byModel) {
    }

    private final Path file;
    private final ObjectMapper mapper = new ObjectMapper();
    /** FR-0040: the same call, counted in the ledger — model, tokens, latency. */
    private fi.otsonip.agentic.app.state.Db ledger;

    public ContextTelemetry mirrorTo(fi.otsonip.agentic.app.state.Db db) {
        this.ledger = db;
        return this;
    }

    public ContextTelemetry(Path dataDir) {
        this.file = dataDir.resolve("context.log");
    }

    /** Never throws: a turn that already ran must not fail because its telemetry line could not. */
    public synchronized void record(Call call) {
        try {
            Files.createDirectories(file.getParent());
            ObjectNode n = mapper.createObjectNode();
            n.put("ts", call.ts().toString());
            n.put("session", call.session());
            n.put("user", call.user());
            n.put("agent", call.agent());
            n.put("model", call.model());
            n.put("budgetTokens", call.budgetTokens());
            n.put("promptTokens", call.promptTokens());
            n.put("messagesIn", call.messagesIn());
            n.put("messagesOut", call.messagesOut());
            n.put("compacted", call.compacted());
            n.put("digestChars", call.digestChars());
            n.put("ms", call.ms());
            Files.writeString(file, mapper.writeValueAsString(n) + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException e) {
            System.err.println("context telemetry: " + e.getMessage());
        }
        if (ledger != null) {
            try {
                ledger.event("llm", call.user(), call.model(), "ok", call.ms(),
                        java.util.Map.of("session", String.valueOf(call.session()),
                                "agent", String.valueOf(call.agent())),
                        java.util.Map.of("promptTokens", call.promptTokens(),
                                "budgetTokens", call.budgetTokens(),
                                "messagesOut", call.messagesOut()),
                        call.compacted() ? "compacted" : null);
            } catch (RuntimeException e) {
                System.err.println("llm ledger: " + e.getMessage());
            }
        }
    }

    /** The last {@code limit} calls, newest first. */
    public List<Call> recent(int limit) {
        List<Call> all = all();
        List<Call> out = new ArrayList<>();
        for (int i = all.size() - 1; i >= 0 && out.size() < limit; i--) {
            out.add(all.get(i));
        }
        return out;
    }

    public List<Call> all() {
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        List<Call> out = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                try {
                    JsonNode n = mapper.readTree(line);
                    out.add(new Call(instant(n.path("ts").asText(null)), n.path("session").asText("-"),
                            n.path("user").asText("-"), n.path("agent").asText("-"),
                            n.path("model").asText("-"), n.path("budgetTokens").asInt(0),
                            n.path("promptTokens").asInt(0), n.path("messagesIn").asInt(0),
                            n.path("messagesOut").asInt(0), n.path("compacted").asBoolean(false),
                            n.path("digestChars").asInt(0), n.path("ms").asLong(0)));
                } catch (IOException e) {
                    // one broken line costs one row, never the page
                }
            }
        } catch (IOException e) {
            return List.of();
        }
        return out;
    }

    public Summary summarise(List<Call> calls) {
        if (calls.isEmpty()) {
            return new Summary(0, 0, 0, 0, 0, Map.of());
        }
        int compacted = 0;
        int max = 0;
        long sum = 0;
        Map<String, Integer> byModel = new LinkedHashMap<>();
        java.util.Set<String> sessions = new java.util.HashSet<>();
        for (Call c : calls) {
            if (c.compacted()) {
                compacted++;
            }
            max = Math.max(max, c.promptTokens());
            sum += c.promptTokens();
            sessions.add(c.session());
            byModel.merge(c.model(), 1, Integer::sum);
        }
        return new Summary(calls.size(), compacted, sessions.size(), max,
                (int) (sum / calls.size()), byModel);
    }

    private static Instant instant(String s) {
        try {
            return s == null || s.isBlank() ? null : Instant.parse(s.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }
}
