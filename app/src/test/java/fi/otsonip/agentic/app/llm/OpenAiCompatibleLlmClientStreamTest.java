package fi.otsonip.agentic.app.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * H1 on the wire: the OpenAI-compatible client really parses {@code text/event-stream}.
 *
 * <p>A fake provider is the only honest way to test this. The fragments arrive split across events,
 * the tool call's arguments arrive in two pieces that are not each valid JSON, and the usage figure
 * only appears at the end — the test asserts all three, because the failure mode of an SSE parser is
 * a silently truncated argument, not a crash.
 */
class OpenAiCompatibleLlmClientStreamTest {

    private HttpServer server;
    private final AtomicReference<String> requestBody = new AtomicReference<>("");

    // One event per line: SSE joins multi-line data with a newline, it does not concatenate it, so
    // a payload split across two "data:" lines would be two broken events — the trap that made the
    // first version of this fixture fail before the client had done anything wrong.
    private static final String STREAM = String.join("\n",
            "data: {\"choices\":[{\"delta\":{\"content\":\"Hei\"}}]}",
            "",
            "data: {\"choices\":[{\"delta\":{\"content\":\", \"}}]}",
            "",
            "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_1\","
                    + "\"function\":{\"name\":\"ui.render\",\"arguments\":\"{\\\"a\\\":\"}}]}}]}",
            "",
            "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,"
                    + "\"function\":{\"arguments\":\"1}\"}}]}}]}",
            "",
            "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}],\"usage\":{\"total_tokens\":42}}",
            "",
            "data: [DONE]",
            "");

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = STREAM.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void fragmentsArriveAndTheAssembledTurnIsTheTruth() {
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        OpenAiCompatibleLlmClient client = new OpenAiCompatibleLlmClient(
                new ObjectMapper(), base, "sk-test", "testimalli");

        List<String> deltas = new ArrayList<>();
        Llm.Turn turn = client.chat(List.of(Llm.Message.user("tervehdi")), List.of(), deltas::add);

        assertEquals(List.of("Hei", ", "), deltas, "the text fragments reach the caller as they arrive");
        assertTrue(requestBody.get().contains("\"stream\":true"), "the request asked for a stream: " + requestBody.get());

        assertEquals("Hei, ", turn.content());
        assertEquals(1, turn.toolCalls().size(), "one call, assembled from fragments");
        Llm.ToolCall call = turn.toolCalls().get(0);
        assertEquals("ui.render", call.name());
        assertEquals("call_1", call.id());
        assertEquals("{\"a\":1}", call.arguments(),
                "arguments split across events must be joined before they are used");
        assertEquals(42, client.lastTokens(), "usage arrives at the end and is still counted");
    }

    @Test
    void aPinnedProviderIsSentAndAnUnpinnedRequestIsNot() {
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        ObjectMapper mapper = new ObjectMapper();

        new OpenAiCompatibleLlmClient(mapper, base, "sk-test", "malli", "DeepSeek")
                .chat(List.of(Llm.Message.user("hei")), List.of(), delta -> { });
        assertTrue(requestBody.get().contains("\"provider\":{\"order\":[\"DeepSeek\"]}"),
                "a pinned client must say so in the request: " + requestBody.get());

        new OpenAiCompatibleLlmClient(mapper, base, "sk-test", "malli")
                .chat(List.of(Llm.Message.user("hei")), List.of(), delta -> { });
        assertTrue(!requestBody.get().contains("\"provider\""),
                "and an unpinned one must not: " + requestBody.get());
    }
}
