package fi.otsonip.agentic.app.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.llm.Llm.LlmException;
import fi.otsonip.agentic.app.llm.Llm.Message;
import fi.otsonip.agentic.app.llm.Llm.ToolCall;
import fi.otsonip.agentic.app.llm.Llm.ToolSpec;
import fi.otsonip.agentic.app.llm.Llm.Turn;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Asks a model the four questions that decide whether it can drive this product.
 *
 * <p>OpenRouter's metadata advertises {@code tools} for models that throttle the very request shape
 * they advertise: one measured free model answered plain text at 200 and returned 429 three times
 * out of three as soon as a {@code tools} array was attached. Advertising is a claim; a probe is a
 * measurement. This class is the measurement.
 *
 * <p>Order matters — cheapest and most decisive first, so a dead model costs one request:
 *
 * <ol>
 *   <li><b>alive</b> — a plain completion with content. If this fails twice the model is dead.</li>
 *   <li><b>tools</b> — one tool offered, one instruction that needs it. Content instead of a call is
 *       a text-only model, which is still useful for conversation but cannot build anything.</li>
 *   <li><b>args</b> — the call must parse as JSON and carry the required argument. A model that
 *       emits a call with broken arguments spends the repair budget on every turn.</li>
 *   <li><b>stream</b> — the first fragment must arrive. The UI shows deltas; a model that only
 *       answers at the end makes the product feel broken even when it is right.</li>
 * </ol>
 *
 * <p>Everything is injectable ({@link Function} client factory, sleep, clock) so the tests run
 * without a network and without waiting.
 */
public final class ModelProbe {

    /** What a probe concluded. The catalog only puts {@link #TOOL_READY} in a build chain. */
    public enum Verdict {
        TOOL_READY,     // alive, calls tools, valid arguments, streams
        TEXT_ONLY,      // alive and useful in conversation, cannot build
        FLAKY,          // worked, then failed: usable only as a last resort
        DEAD            // did not answer at all
    }

    /** The measurement, small enough to persist and compare. */
    public record Result(String model, Verdict verdict, boolean alive, boolean tools, boolean args,
                         boolean stream, long latencyMs, List<String> notes) {

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("model", model);
            m.put("verdict", verdict.name());
            m.put("alive", alive);
            m.put("tools", tools);
            m.put("args", args);
            m.put("stream", stream);
            m.put("latencyMs", latencyMs);
            m.put("notes", notes);
            return m;
        }
    }

    /**
     * Two probes are better than one: a free endpoint that answers now and throttles in a minute is
     * not "tool ready", it is flaky — and pinning to it would trade a visible failover for a silent
     * one. Mixing a success with a failure is exactly what {@link Verdict#FLAKY} is for.
     */
    public static Result merge(List<Result> trials) {
        if (trials.isEmpty()) {
            throw new IllegalArgumentException("no trials");
        }
        Result first = trials.get(0);
        if (trials.size() == 1) {
            return first;
        }
        boolean allReady = trials.stream().allMatch(r -> r.verdict() == Verdict.TOOL_READY);
        boolean anyReady = trials.stream().anyMatch(r -> r.verdict() == Verdict.TOOL_READY);
        boolean allText = trials.stream().allMatch(r -> r.verdict() == Verdict.TEXT_ONLY);
        Verdict verdict;
        if (allReady) {
            verdict = Verdict.TOOL_READY;
        } else if (anyReady) {
            verdict = Verdict.FLAKY;      // worked once, failed once: a last resort, not a default
        } else if (allText) {
            verdict = Verdict.TEXT_ONLY;
        } else if (trials.stream().anyMatch(r -> r.alive())) {
            verdict = Verdict.FLAKY;
        } else {
            verdict = Verdict.DEAD;
        }
        List<String> notes = new ArrayList<>();
        for (int i = 0; i < trials.size(); i++) {
            for (String n : trials.get(i).notes()) {
                notes.add("trial " + (i + 1) + ": " + n);
            }
        }
        long latency = trials.stream().mapToLong(Result::latencyMs).min().orElse(0);
        return new Result(first.model(), verdict,
                trials.stream().anyMatch(Result::alive),
                trials.stream().allMatch(Result::tools),
                trials.stream().allMatch(Result::args),
                trials.stream().allMatch(Result::stream), latency, notes);
    }

    private final ObjectMapper mapper = new ObjectMapper();
    private final Function<String, Llm.Client> clients;
    private final java.util.function.LongConsumer sleeper;
    private final int attempts;

    public ModelProbe(Function<String, Llm.Client> clients) {
        this(clients, ms -> {
            try {
                Thread.sleep(ms);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, 2);
    }

    ModelProbe(Function<String, Llm.Client> clients, java.util.function.LongConsumer sleeper,
               int attempts) {
        this.clients = clients;
        this.sleeper = sleeper;
        this.attempts = Math.max(1, attempts);
    }

    private static final List<ToolSpec> ONE_TOOL = List.of(new ToolSpec("graph.load",
            "Load a process graph by name.",
            Map.of("type", "object", "properties", Map.of("name", Map.of("type", "string")),
                    "required", List.of("name"))));

    public Result probe(String model) {
        List<String> notes = new ArrayList<>();
        Llm.Client client;
        try {
            client = clients.apply(model);
        } catch (RuntimeException e) {
            return new Result(model, Verdict.DEAD, false, false, false, false, 0,
                    List.of("client could not be built: " + e.getMessage()));
        }

        // 1. alive
        long started = System.nanoTime();
        Turn text = callWithRetry(client, List.of(Message.user("Reply with exactly: OK")), List.of(),
                notes, "alive");
        long latency = (System.nanoTime() - started) / 1_000_000;
        if (text == null || text.content() == null || text.content().isBlank()) {
            return new Result(model, Verdict.DEAD, false, false, false, false, latency, notes);
        }

        // 2. tools
        Turn toolTurn = callWithRetry(client,
                List.of(Message.user("Load the graph named huoltajuus. Use the tool.")), ONE_TOOL,
                notes, "tools");
        ToolCall call = toolTurn == null || toolTurn.toolCalls().isEmpty()
                ? null : toolTurn.toolCalls().get(0);
        if (call == null) {
            notes.add("answered in prose where a tool call was required");
            return new Result(model, Verdict.TEXT_ONLY, true, false, false, false, latency, notes);
        }

        // 3. arguments
        boolean argsOk = false;
        try {
            JsonNode args = mapper.readTree(call.arguments() == null ? "{}" : call.arguments());
            argsOk = args.hasNonNull("name") && !args.get("name").asText().isBlank();
            if (!argsOk) {
                notes.add("tool call without the required 'name': " + call.arguments());
            }
        } catch (Exception e) {
            notes.add("tool arguments are not JSON: " + call.arguments());
        }
        if (!argsOk) {
            return new Result(model, Verdict.TEXT_ONLY, true, true, false, false, latency, notes);
        }

        // 4. streaming — the first fragment, not the whole answer
        boolean[] first = {false};
        long t0 = System.nanoTime();
        try {
            client.chat(List.of(Message.user("Count to three.")), List.of(),
                    d -> first[0] = true);
            if (!first[0]) {
                notes.add("no delta arrived before the turn ended");
            }
        } catch (RuntimeException e) {
            notes.add("streaming failed: " + e.getMessage());
        }

        Verdict verdict = first[0] ? Verdict.TOOL_READY : Verdict.TEXT_ONLY;
        return new Result(model, verdict, true, true, true, first[0],
                (System.nanoTime() - t0) / 1_000_000, notes);
    }

    private Turn callWithRetry(Llm.Client client, List<Message> messages, List<ToolSpec> tools,
                               List<String> notes, String label) {
        RuntimeException last = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                return client.chat(messages, tools);
            } catch (LlmException e) {
                last = e;
                // A 404 means this model does not exist; asking again wastes a slot, not a second.
                if (e.status() == 404 || e.status() == 400 || e.status() == 401 || e.status() == 403) {
                    notes.add(label + ": " + e.status() + " — " + shortMessage(e));
                    return null;
                }
                if (attempt < attempts) {
                    sleeper.accept(1500L * attempt);
                }
            } catch (RuntimeException e) {
                last = e;
                if (attempt < attempts) {
                    sleeper.accept(1500L * attempt);
                }
            }
        }
        notes.add(label + ": " + (last == null ? "no answer" : shortMessage(last)));
        return null;
    }

    private static String shortMessage(RuntimeException e) {
        String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return m.length() > 120 ? m.substring(0, 120) : m;
    }
}
