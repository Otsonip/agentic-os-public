package fi.otsonip.agentic.core.coord;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The inter-agent channel: typed messages with a correlation id, ordered by a global sequence.
 *
 * <p>Deliberately boring. Agents talk to each other, and a human can read the whole conversation
 * from one ordered log — which is the property that makes a multi-agent system debuggable at all.
 * There is no delivery guarantee beyond "in the mailbox until drained", because anything stronger
 * needs a store that outlives the process, and that is a later phase.
 *
 * <p>{@code to = "*"} broadcasts: every agent except the sender gets a copy.
 */
public final class MessageBus {

    public enum Kind {REQUEST, RESPONSE, NOTIFY}

    public record Message(long seq, String id, String from, String to, String topic, Kind kind,
                          String correlationId, String payload, long at) {
    }

    private final AtomicLong sequence = new AtomicLong();
    private final Map<String, Deque<Message>> mailboxes = new LinkedHashMap<>();
    private final Deque<Message> log = new ArrayDeque<>();
    private final java.util.function.LongSupplier clock;

    public MessageBus() {
        this(System::currentTimeMillis);
    }

    public MessageBus(java.util.function.LongSupplier clock) {
        this.clock = clock;
    }

    public synchronized Message send(String from, String to, String topic, Kind kind,
                                     String correlationId, String payload) {
        require(from, "from");
        require(to, "to");
        require(topic, "topic");
        long seq = sequence.incrementAndGet();
        Message m = new Message(seq, "m" + seq, from, to,
                topic, kind == null ? Kind.NOTIFY : kind, correlationId, payload, clock.getAsLong());
        if ("*".equals(to)) {
            // Fan out to every agent that exists at send time; "*" keeps the record itself.
            for (String box : List.copyOf(mailboxes.keySet())) {
                if (!box.equals(from)) {
                    mailboxes.get(box).add(m);
                }
            }
        }
        mailboxes.computeIfAbsent(to, k -> new ArrayDeque<>()).add(m);
        log.add(m);
        if (log.size() > 2000) {
            log.removeFirst();
        }
        return m;
    }

    /** Removes and returns everything addressed to {@code agent}, oldest first. */
    public synchronized List<Message> drain(String agent) {
        Deque<Message> box = mailboxes.get(agent);
        if (box == null || box.isEmpty()) {
            return List.of();
        }
        List<Message> out = new ArrayList<>(box);
        box.clear();
        return out;
    }

    public synchronized List<Message> peek(String agent) {
        Deque<Message> box = mailboxes.get(agent);
        return box == null ? List.of() : List.copyOf(box);
    }

    /** Whole conversation, oldest first — the audit trail. */
    public synchronized List<Message> log(int limit) {
        List<Message> all = new ArrayList<>(log);
        int from = Math.max(0, all.size() - Math.max(1, limit));
        return List.copyOf(all.subList(from, all.size()));
    }

    public synchronized int pending(String agent) {
        Deque<Message> box = mailboxes.get(agent);
        return box == null ? 0 : box.size();
    }

    private static void require(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
    }
}
