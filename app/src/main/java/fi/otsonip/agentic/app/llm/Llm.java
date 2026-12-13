package fi.otsonip.agentic.app.llm;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/** Provider-neutral chat/tool protocol. One interface, two implementations (HTTP + stub). */
public final class Llm {

    private Llm() {
    }

    public static final String SYSTEM = "system";
    public static final String USER = "user";
    public static final String ASSISTANT = "assistant";
    public static final String TOOL = "tool";

    public record Message(String role, String content, List<ToolCall> toolCalls, String toolCallId) {

        public static Message system(String c) {
            return new Message(SYSTEM, c, List.of(), null);
        }

        public static Message user(String c) {
            return new Message(USER, c, List.of(), null);
        }

        public static Message assistant(String c) {
            return new Message(ASSISTANT, c, List.of(), null);
        }

        public static Message assistant(List<ToolCall> calls) {
            return new Message(ASSISTANT, null, calls, null);
        }

        public static Message tool(String callId, String content) {
            return new Message(TOOL, content, List.of(), callId);
        }
    }

    /** A tool invocation requested by the model. {@code arguments} is raw JSON text. */
    public record ToolCall(String id, String name, String arguments) {
    }

    /** A tool the model may call. {@code parameters} is a JSON Schema object. */
    public record ToolSpec(String name, String description, Map<String, Object> parameters) {
    }

    public record Turn(String content, List<ToolCall> toolCalls) {

        public Turn {
            toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
        }

        public static Turn text(String content) {
            return new Turn(content, List.of());
        }
    }

    public interface Client {
        Turn chat(List<Message> messages, List<ToolSpec> tools);

        /**
         * The same turn, reported as it arrives. The default implementation calls {@link #chat} and
         * hands over the finished text in one piece, so a client that cannot stream is still
         * correct; a client that can stream overrides this and calls {@code onDelta} per fragment.
         *
         * <p>Whatever the client does here, the final {@link Turn} is the truth: the loop stores it
         * in the transcript and the UI replaces the streamed text with the rendered answer. Deltas
         * are a preview, never the record.
         */
        default Turn chat(List<Message> messages, List<ToolSpec> tools,
                          java.util.function.Consumer<String> onDelta) {
            Turn turn = chat(messages, tools);
            if (turn.content() != null && !turn.content().isEmpty()) {
                onDelta.accept(turn.content());
            }
            return turn;
        }

        /** Provider label shown in the UI. */
        String provider();
    }

    /** Raised for any transport/provider problem; the loop turns it into a chat message. */
    public static final class LlmException extends RuntimeException {

        private final int status;

        public LlmException(String message) {
            this(message, null, -1);
        }

        public LlmException(String message, Throwable cause) {
            this(message, cause, -1);
        }

        public LlmException(String message, Throwable cause, int status) {
            super(message, cause);
            this.status = status;
        }

        /** HTTP status when the failure came from the provider, -1 for local/transport errors. */
        public int status() {
            return status;
        }
    }

    public static JsonNode parseOrEmpty(com.fasterxml.jackson.databind.ObjectMapper mapper, String json) {
        try {
            return json == null || json.isBlank() ? mapper.createObjectNode() : mapper.readTree(json);
        } catch (Exception e) {
            return mapper.createObjectNode();
        }
    }
}
