package fi.otsonip.agentic.app.agent;

import fi.otsonip.agentic.app.llm.Llm.Message;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Keeps the prompt inside a budget without losing the thread.
 *
 * <p>Until now the session's message list grew for as long as the session lived and every turn sent
 * all of it. Nothing fails when that happens — the model simply starts forgetting the middle, and the
 * quality drops in a way no test notices. A budget makes the drop visible and controlled: the oldest
 * turns are replaced by a deterministic digest, and the most recent turns are kept verbatim.
 *
 * <p>Three rules, each earned:
 *
 * <ul>
 *   <li><b>The system messages stay.</b> They are the rules of the turn; summarising them would be
 *       summarising the law.</li>
 *   <li><b>The digest is built, not generated.</b> Asking a model to summarise its own history costs a
 *       call and can invent facts; counting what happened cannot.</li>
 *   <li><b>The tail is kept whole.</b> Recent messages are what the model is actually working on.</li>
 * </ul>
 *
 * <p>Trimming is per request: the session keeps the full history for the UI and for reports. The
 * budget only decides what the model sees.
 *
 * <p>The budget bounds the <em>conversation</em>, not the instructions: the system prompt is always
 * kept whole, because dropping the rules to save space is the definition of a wrong trade. So the
 * promise is "conversation content stays under the budget", and the total prompt is that plus the
 * system messages.
 */
public final class ContextBudget {

    /** Roughly four characters per token across the providers we use; good enough to bound a prompt. */
    private static final int CHARS_PER_TOKEN = 4;
    private static final int DIGEST_RESERVE = 900;

    private final int maxChars;
    private final int maxTokens;

    public ContextBudget(int maxTokens) {
        // A floor, not a target: below ~800 characters the budget cannot hold even one turn plus the
        // digest, and trimming would be indistinguishable from amnesia. Small values are for demos.
        this.maxTokens = maxTokens;
        this.maxChars = Math.max(800, maxTokens * CHARS_PER_TOKEN);
    }

    /** The token budget this instance enforces, for the telemetry line. */
    public int maxTokens() {
        return maxTokens;
    }

    public int maxChars() {
        return maxChars;
    }

    public static int chars(Message m) {
        int n = m.content() == null ? 0 : m.content().length();
        if (m.toolCalls() != null) {
            for (var call : m.toolCalls()) {
                n += (call.name() == null ? 0 : call.name().length())
                        + (call.arguments() == null ? 0 : call.arguments().length());
            }
        }
        return n;
    }

    public static int chars(List<Message> messages) {
        int n = 0;
        for (Message m : messages) {
            n += chars(m);
        }
        return n;
    }

    /** The messages to send: unchanged when they fit, otherwise system + digest + as much tail as fits. */
    public List<Message> fit(List<Message> messages) {
        if (messages == null || messages.isEmpty() || chars(messages) <= maxChars) {
            return messages;
        }
        List<Message> head = new ArrayList<>();
        int headChars = 0;
        int firstTail = 0;
        while (firstTail < messages.size() && "system".equals(messages.get(firstTail).role())) {
            head.add(messages.get(firstTail));
            headChars += chars(messages.get(firstTail));
            firstTail++;
        }

        int room = maxChars - DIGEST_RESERVE;
        List<Message> tail = new ArrayList<>();
        int used = 0;
        for (int i = messages.size() - 1; i >= firstTail; i--) {
            int size = chars(messages.get(i));
            if (used + size > room && !tail.isEmpty()) {
                break;
            }
            tail.add(0, messages.get(i));
            used += size;
        }

        List<Message> dropped = messages.subList(firstTail, messages.size() - tail.size());
        List<Message> out = new ArrayList<>(head);
        if (!dropped.isEmpty()) {
            out.add(Message.system(digest(dropped)));
        }
        out.addAll(tail);
        return out;
    }

    /**
     * What happened in the part that no longer fits: who asked what, which tools ran, what failed.
     * Deliberately plain text — it is read by a model and by a person debugging the budget.
     */
    public static String digest(List<Message> dropped) {
        Set<String> tools = new LinkedHashSet<>();
        List<String> asks = new ArrayList<>();
        int failedTools = 0;
        for (Message m : dropped) {
            // The language marker is an instruction, not something the user said — but the user's
            // words travel in the same message, so the marker is stripped, not the message dropped.
            // Any other bracketed prefix (the turn-budget nudge, a previous digest) is the harness
            // talking to itself and is skipped.
            if ("user".equals(m.role()) && m.content() != null && !m.content().isBlank()) {
                String text = m.content();
                if (text.startsWith("[Answer in")) {
                    // 10 is the newline code point: indexOf(int) avoids a char literal here, which
                    // editors and scripted edits kept turning into a real line break.
                    int nl = text.indexOf(10);
                    text = nl >= 0 ? text.substring(nl + 1) : "";
                }
                if (!text.isBlank() && !text.startsWith("[")) {
                    asks.add(clip(text));
                }
            }
            if (m.toolCalls() != null) {
                for (var call : m.toolCalls()) {
                    if (call.name() != null) {
                        tools.add(call.name());
                    }
                }
            }
            if ("tool".equals(m.role()) && m.content() != null
                    && m.content().contains("\"ok\":false")) {
                failedTools++;
            }
        }
        StringBuilder b = new StringBuilder();
        b.append("[session digest] The earlier part of this session no longer fits in the prompt. ")
                .append("What happened, from the transcript:\n");
        b.append("- messages dropped: ").append(dropped.size()).append('\n');
        if (!asks.isEmpty()) {
            b.append("- the user asked: ");
            int shown = 0;
            for (String ask : asks) {
                if (shown == 5) {
                    b.append("…");
                    break;
                }
                b.append(shown == 0 ? "" : " | ").append('"').append(ask).append('"');
                shown++;
            }
            b.append('\n');
        }
        if (!tools.isEmpty()) {
            b.append("- tools used: ").append(String.join(", ", tools)).append('\n');
        }
        if (failedTools > 0) {
            b.append("- failed tool calls: ").append(failedTools).append('\n');
        }
        b.append("Continue from the messages after this one; do not repeat what is described here.");
        return b.toString();
    }

    private static String clip(String s) {
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > 90 ? t.substring(0, 90) + "…" : t;
    }
}
