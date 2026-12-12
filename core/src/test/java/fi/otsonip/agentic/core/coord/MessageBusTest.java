package fi.otsonip.agentic.core.coord;

import fi.otsonip.agentic.core.coord.MessageBus.Kind;
import fi.otsonip.agentic.core.coord.MessageBus.Message;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageBusTest {

    private final long[] now = {500};
    private final MessageBus bus = new MessageBus(() -> now[0]);

    @Test
    void sequenceIsGlobalAndMonotonic() {
        Message a = bus.send("alice", "bob", "task", Kind.REQUEST, "c1", "{}");
        Message b = bus.send("carol", "dave", "task", Kind.NOTIFY, null, "{}");
        assertEquals(1, a.seq());
        assertEquals(2, b.seq());
        assertEquals("m1", a.id());
    }

    @Test
    void drainEmptiesTheMailboxButPeekDoesNot() {
        bus.send("alice", "bob", "task", Kind.REQUEST, "c1", "{\"n\":1}");
        bus.send("alice", "bob", "task", Kind.REQUEST, "c2", "{\"n\":2}");

        assertEquals(2, bus.peek("bob").size());
        assertEquals(2, bus.peek("bob").size());

        List<Message> drained = bus.drain("bob");
        assertEquals(2, drained.size());
        assertEquals("m1", drained.get(0).id());
        assertEquals("c2", drained.get(1).correlationId());
        assertTrue(bus.drain("bob").isEmpty());
    }

    @Test
    void broadcastReachesExistingAgentsOnly() {
        bus.send("alice", "bob", "hello", Kind.NOTIFY, null, "{}");   // creates bob's mailbox
        bus.send("alice", "*", "maintenance", Kind.NOTIFY, null, "{}");

        assertEquals(2, bus.peek("bob").size());
        assertEquals(0, bus.peek("alice").size(), "sender must not receive its own broadcast");
        assertEquals(1, bus.peek("*").size(), "'*' keeps the record of the broadcast");
        assertEquals(0, bus.peek("late-joiner").size(),
                "fan-out is at send time: an agent that did not exist yet is not retroactively notified");
    }

    @Test
    void logKeepsTheWholeConversationInOrder() {
        bus.send("a", "b", "t1", Kind.REQUEST, null, "{}");
        now[0] = 900;
        bus.send("b", "a", "t1", Kind.RESPONSE, "c1", "{}");
        List<Message> log = bus.log(10);
        assertEquals(2, log.size());
        assertEquals("a", log.get(0).from());
        assertEquals(Kind.RESPONSE, log.get(1).kind());
        assertEquals(900, log.get(1).at());
    }

    @Test
    void pendingCountTracksTheMailbox() {
        bus.send("a", "b", "t", Kind.NOTIFY, null, "{}");
        assertEquals(1, bus.pending("b"));
        bus.drain("b");
        assertEquals(0, bus.pending("b"));
    }
}
