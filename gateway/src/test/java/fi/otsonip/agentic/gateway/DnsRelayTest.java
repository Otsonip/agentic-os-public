package fi.otsonip.agentic.gateway;

import fi.otsonip.agentic.core.egress.EgressPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The DNS relay decides before it forwards. The important test is not that resolution works — it is
 * that a name nobody allowed never reaches the upstream resolver.
 */
class DnsRelayTest {

    private DatagramSocket upstream;
    private DnsRelay relay;

    @AfterEach
    void stop() {
        if (relay != null) {
            relay.close();
        }
        if (upstream != null) {
            upstream.close();
        }
    }

    /** Builds a query for {@code name}: header + one question, type A, class IN. */
    private static byte[] query(int id, String name) {
        byte[] qname = new byte[name.length() + 2];
        int i = 0;
        for (String label : name.split("\\.")) {
            qname[i++] = (byte) label.length();
            for (char c : label.toCharArray()) {
                qname[i++] = (byte) c;
            }
        }
        qname[i] = 0;
        byte[] packet = new byte[12 + qname.length + 4];
        packet[0] = (byte) (id >> 8);
        packet[1] = (byte) id;
        packet[2] = 1;              // RD
        packet[5] = 1;              // QDCOUNT = 1
        System.arraycopy(qname, 0, packet, 12, qname.length);
        packet[packet.length - 4] = 0;
        packet[packet.length - 3] = 1;   // QTYPE = A
        packet[packet.length - 1] = 1;   // QCLASS = IN
        return packet;
    }

    private DatagramSocket upstreamStub(AtomicInteger seen) throws Exception {
        DatagramSocket socket = new DatagramSocket(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
        Thread.ofVirtual().start(() -> {
            byte[] buffer = new byte[512];
            while (!socket.isClosed()) {
                try {
                    DatagramPacket in = new DatagramPacket(buffer, buffer.length);
                    socket.receive(in);
                    seen.incrementAndGet();
                    byte[] answer = java.util.Arrays.copyOf(in.getData(), in.getLength());
                    answer[2] |= (byte) 0x80;    // QR
                    socket.send(new DatagramPacket(answer, answer.length, in.getAddress(), in.getPort()));
                } catch (Exception e) {
                    return;
                }
            }
        });
        return socket;
    }

    private DnsRelay start(EgressPolicy policy, Path audit) throws Exception {
        upstream = upstreamStub(new AtomicInteger());
        return new DnsRelay("127.0.0.1", 0, policy, (InetSocketAddress) upstream.getLocalSocketAddress(),
                audit, "sbx-1");
    }

    /** The audit line is written after the reply is sent, so wait for it instead of racing it. */
    private static String awaitLog(Path audit, String needle) throws Exception {
        long deadline = System.currentTimeMillis() + 3000;
        String log = "";
        while (System.currentTimeMillis() < deadline) {
            log = Files.readString(audit);
            if (log.contains(needle)) {
                return log;
            }
            Thread.sleep(25);
        }
        return log;
    }

    private static byte[] ask(DnsRelay relay, byte[] query) throws Exception {
        try (DatagramSocket client = new DatagramSocket()) {
            client.setSoTimeout(3000);
            client.send(new DatagramPacket(query, query.length,
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), relay.port())));
            byte[] buffer = new byte[512];
            DatagramPacket answer = new DatagramPacket(buffer, buffer.length);
            client.receive(answer);
            return java.util.Arrays.copyOf(answer.getData(), answer.getLength());
        }
    }

    @Test
    void anAllowlistedNameIsForwardedAndAnswered() throws Exception {
        AtomicInteger seen = new AtomicInteger();
        upstream = upstreamStub(seen);
        Path audit = Files.createTempFile("dns-audit", ".log");
        relay = new DnsRelay("127.0.0.1", 0, PolicyFile.parse("example.com:443"),
                (InetSocketAddress) upstream.getLocalSocketAddress(), audit, "sbx-1");
        relay.start();

        byte[] answer = ask(relay, query(0x1234, "example.com"));

        assertEquals(0x12, answer[0] & 0xff, "the id is preserved");
        assertEquals(0x34, answer[1] & 0xff);
        assertEquals(1, seen.get(), "the upstream resolver was asked once");
        assertTrue(awaitLog(audit, "verdict=allow").contains("verdict=allow"), "the resolution is audited");
    }

    @Test
    void aNameThatIsNotAllowedGetsNxdomainAndTheUpstreamIsNeverAsked() throws Exception {
        AtomicInteger seen = new AtomicInteger();
        upstream = upstreamStub(seen);
        Path audit = Files.createTempFile("dns-audit", ".log");
        relay = new DnsRelay("127.0.0.1", 0, PolicyFile.parse("example.com:443"),
                (InetSocketAddress) upstream.getLocalSocketAddress(), audit, "sbx-1");
        relay.start();

        byte[] answer = ask(relay, query(7, "exfil.evil.example"));

        assertEquals(3, answer[3] & 0x0f, "NXDOMAIN: the name does not exist, as far as this sandbox knows");
        assertEquals(0, seen.get(), "the name must not leak to a resolver we do not control");
        String log = awaitLog(audit, "verdict=deny");
        assertTrue(log.contains("verdict=deny"), log);
        assertTrue(log.contains("exfil.evil.example"), log);
    }

    @Test
    void aMalformedPacketIsFormErrNotACrash() throws Exception {
        relay = start(PolicyFile.parse("example.com:443"), Files.createTempFile("dns-audit", ".log"));
        relay.start();
        byte[] answer = ask(relay, new byte[] {1, 2, 3, 4, 5});
        assertEquals(1, answer[3] & 0x0f);
    }

    @Test
    void theQuestionParserReadsLabelsAndRefusesResponses() {
        byte[] q = query(1, "api.github.com");
        assertEquals("api.github.com", DnsRelay.questionName(q));
        q[2] |= (byte) 0x80;
        assertEquals(null, DnsRelay.questionName(q), "a response is not a query");
    }
}
