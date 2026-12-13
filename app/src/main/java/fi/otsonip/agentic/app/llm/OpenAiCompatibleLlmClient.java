package fi.otsonip.agentic.app.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.llm.Llm.LlmException;
import fi.otsonip.agentic.app.llm.Llm.Message;
import fi.otsonip.agentic.app.llm.Llm.ToolCall;
import fi.otsonip.agentic.app.llm.Llm.ToolSpec;
import fi.otsonip.agentic.app.llm.Llm.Turn;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal OpenAI-compatible chat client (OpenRouter, vLLM, Ollama, OpenAI itself).
 *
 * <p>Hand-rolled on purpose: the harness cares about exactly three things — messages, tool
 * definitions and tool calls — and pinning those to a 200-line client is cheaper than tracking a
 * framework's abstraction churn. {@code temperature} is 0 and the body is deterministic, so the
 * only nondeterminism left in the system is the model itself, which the TLA+ spec treats
 * explicitly as an environment action.
 */
public final class OpenAiCompatibleLlmClient implements Llm.Client {

    /** Shared, because a client per request would never reuse a connection. */
    private static final java.net.http.HttpClient STREAM_CLIENT = java.net.http.HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .build();

    private final RestClient http;
    private final ObjectMapper mapper;
    private final String model;
    private final String baseUrl;
    private final String apiKey;
    /** OpenRouter extension: keep one upstream provider, so an eval measures a model, not routing. */
    private final String providerPin;
    /** Tokens reported by the last successful call, 0 when the provider omitted usage. */
    private volatile int lastTokens;

    public OpenAiCompatibleLlmClient(ObjectMapper mapper, String baseUrl, String apiKey, String model) {
        this(mapper, baseUrl, apiKey, model, null);
    }

    /**
     * @param providerPin upstream provider to order first (e.g. {@code DeepSeek}); blank keeps the
     *                    provider's own routing. Pinning is what makes an eval repeatable — the same
     *                    model served by a different backend is a different answer.
     */
    public OpenAiCompatibleLlmClient(ObjectMapper mapper, String baseUrl, String apiKey, String model,
                                     String providerPin) {
        this.mapper = mapper;
        this.model = model;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.apiKey = apiKey;
        this.providerPin = providerPin;
        this.http = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .defaultHeader("Content-Type", "application/json")
                .build();
    }

    @Override
    public String provider() {
        return "openai-compatible·" + model;
    }

    /** {@code usage.total_tokens} from the last successful call; 0 when the provider omitted it. */
    public int lastTokens() {
        return lastTokens;
    }

    @Override
    public Turn chat(List<Message> messages, List<ToolSpec> tools) {
        ObjectNode body = body(messages, tools, false);

        JsonNode response;
        try {
            response = http.post()
                    .uri("/chat/completions")
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (org.springframework.web.client.RestClientResponseException e) {
            // The status is what tells the router whether to fail over: 429 (rate limit) and
            // 402 (out of credits) mean "try the next model", 400/401 mean "fix the request".
            throw new LlmException("LLM call failed: " + e.getStatusCode() + " " + e.getStatusText(),
                    e, e.getStatusCode().value());
        } catch (RestClientException e) {
            throw new LlmException("LLM call failed: " + e.getMessage(), e);
        }
        if (response == null || !response.has("choices") || response.get("choices").isEmpty()) {
            throw new LlmException("LLM returned no choices");
        }
        JsonNode message = response.get("choices").get(0).path("message");
        this.lastTokens = response.path("usage").path("total_tokens").asInt(0);
        String content = message.hasNonNull("content") ? message.get("content").asText() : null;
        List<ToolCall> calls = new ArrayList<>();
        if (message.has("tool_calls")) {
            for (JsonNode call : message.get("tool_calls")) {
                calls.add(new ToolCall(
                        call.path("id").asText("call_" + calls.size()),
                        call.path("function").path("name").asText(),
                        call.path("function").path("arguments").asText("{}")));
            }
        }
        return new Turn(content, calls);
    }

    /** One request body, used by both the plain and the streaming call: two copies would drift. */
    private ObjectNode body(List<Message> messages, List<ToolSpec> tools, boolean stream) {
        ObjectNode body = mapper.createObjectNode();
        if (stream) {
            body.put("stream", true);
        }
        body.put("model", model);
        body.put("temperature", 0);
        if (providerPin != null && !providerPin.isBlank()) {
            body.putObject("provider").putArray("order").add(providerPin);
        }
        body.put("max_tokens", 4096);

        ArrayNode msgs = body.putArray("messages");
        for (Message m : messages) {
            ObjectNode n = msgs.addObject();
            n.put("role", m.role());
            if (m.content() != null) {
                n.put("content", m.content());
            } else if (Llm.TOOL.equals(m.role())) {
                n.put("content", "");
            }
            if (!m.toolCalls().isEmpty()) {
                ArrayNode calls = n.putArray("tool_calls");
                for (ToolCall c : m.toolCalls()) {
                    ObjectNode call = calls.addObject();
                    call.put("id", c.id());
                    call.put("type", "function");
                    ObjectNode fn = call.putObject("function");
                    fn.put("name", c.name());
                    fn.put("arguments", c.arguments() == null ? "{}" : c.arguments());
                }
            }
            if (m.toolCallId() != null) {
                n.put("tool_call_id", m.toolCallId());
            }
        }

        if (!tools.isEmpty()) {
            ArrayNode toolsNode = body.putArray("tools");
            for (ToolSpec t : tools) {
                ObjectNode tool = toolsNode.addObject();
                tool.put("type", "function");
                ObjectNode fn = tool.putObject("function");
                fn.put("name", t.name());
                fn.put("description", t.description());
                fn.set("parameters", mapper.valueToTree(t.parameters()));
            }
            body.put("tool_choice", "auto");
        }

        return body;
    }

    /**
     * The same turn, streamed. OpenRouter and every OpenAI-compatible endpoint answer
     * {@code stream: true} with {@code text/event-stream}; the first line of each event carries one
     * fragment of the answer.
     *
     * <p>Fragments are a preview and the assembled turn is the record: the loop stores the returned
     * {@link Turn}, so a provider that streams something different from what it finally reports
     * (it happens when a tool call is cut short) cannot leave the transcript disagreeing with the
     * screen. Tool-call fragments are accumulated by index — the arguments arrive split across
     * events and are only valid JSON once the stream ends.
     */
    @Override
    public Turn chat(List<Message> messages, List<ToolSpec> tools,
                     java.util.function.Consumer<String> onDelta) {
        ObjectNode body = body(messages, tools, true);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(java.net.URI.create(baseUrl + "/chat/completions"))
                .timeout(timeout())
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();

        StringBuilder content = new StringBuilder();
        java.util.Map<Integer, StringBuilder> names = new java.util.TreeMap<>();
        java.util.Map<Integer, StringBuilder> args = new java.util.TreeMap<>();
        java.util.Map<Integer, String> ids = new java.util.TreeMap<>();

        try (java.io.BufferedReader lines = new java.io.BufferedReader(new java.io.InputStreamReader(
                STREAM_CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream()).body(),
                java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = lines.readLine()) != null) {
                if (line.isEmpty() || line.startsWith(":")) {
                    continue;
                }
                if (!line.startsWith("data:")) {
                    continue;
                }
                String payload = line.substring(5).strip();
                if ("[DONE]".equals(payload)) {
                    break;
                }
                JsonNode event = mapper.readTree(payload);
                JsonNode usage = event.path("usage");
                if (usage.has("total_tokens")) {
                    lastTokens = usage.path("total_tokens").asInt(lastTokens);
                }
                JsonNode choice = event.path("choices").path(0);
                JsonNode delta = choice.path("delta");
                if (delta.hasNonNull("content")) {
                    String fragment = delta.get("content").asText();
                    content.append(fragment);
                    onDelta.accept(fragment);
                }
                for (JsonNode call : delta.path("tool_calls")) {
                    int index = call.path("index").asInt(0);
                    if (call.hasNonNull("id")) {
                        ids.put(index, call.get("id").asText());
                    }
                    JsonNode fn = call.path("function");
                    if (fn.hasNonNull("name")) {
                        names.computeIfAbsent(index, k -> new StringBuilder()).append(fn.get("name").asText());
                    }
                    if (fn.hasNonNull("arguments")) {
                        args.computeIfAbsent(index, k -> new StringBuilder()).append(fn.get("arguments").asText());
                    }
                }
            }
        } catch (java.io.IOException e) {
            throw new LlmException("LLM stream failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("LLM stream interrupted", e);
        }

        List<ToolCall> calls = new ArrayList<>();
        for (int index : names.keySet()) {
            calls.add(new ToolCall(
                    ids.getOrDefault(index, "call_" + index),
                    names.get(index).toString(),
                    args.getOrDefault(index, new StringBuilder("{}")).toString()));
        }
        return new Turn(content.isEmpty() ? null : content.toString(), calls);
    }

    static Duration timeout() {
        return Duration.ofSeconds(120);
    }
}
