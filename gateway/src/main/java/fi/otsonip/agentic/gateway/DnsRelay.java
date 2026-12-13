package fi.otsonip.agentic.gateway;

import fi.otsonip.agentic.core.egress.EgressPolicy;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * A DNS relay that answers before it forwards, so a name that no rule allows is never even asked about.
 *
 * <p>Why this exists: a sandbox that ignores the proxy still resolves names. Without a resolver of our
 * own, the only thing we would ever learn about such a client is that something went wrong — and a
 * client that tunnels data in DNS labels would look like ordinary traffic. With it, the name is visible
 * before the connection, the name is a decision, and a refused name is answered with NXDOMAIN locally
 * (nothing is leaked upstream to a resolver we do not control).
 *
 * <p>The test for "may this name be resolved" is the same policy the tunnel uses: allowed if either 443
 * or 80 is declared for the name. A name that is allowed for neither is not a name this sandbox has any
 * business resolving.
 *
 * <p>Only the header and the question are parsed; answers are passed through untouched. That is enough
 * to decide and to log, and it means a resolver feature (EDNS, DNSSEC records) cannot break the relay.
 */
public final class DnsRelay implements AutoCloseable {

    private static final int MAX_PACKET = 4096;

    private final DatagramSocket socket;
    private final EgressPolicy policy;
    private final InetSocketAddress upstream;
    private final EgressAudit audit;
    private final String actor;
    private volatile boolean running;

    public DnsRelay(String bind, int port, EgressPolicy policy, InetSocketAddress upstream,
                    Path auditFile, String actor) throws IOException {
        this.socket = new DatagramSocket(new InetSocketAddress(InetAddress.getByName(bind), port));
        this.socket.setSoTimeout(500);
        this.policy = policy;
        this.upstream = upstream;
        this.audit = new EgressAudit(auditFile);
        this.actor = actor == null || actor.isBlank() ? "dns" : actor;
    }

    public int port() {
        return socket.getLocalPort();
    }

    public void start() {
        running = true;
        Thread.ofVirtual().name("gateway-dns").start(this::loop);
    }

    private void loop() {
        byte[] buffer = new byte[MAX_PACKET];
        while (running) {
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            try {
                socket.receive(packet);
            } catch (SocketTimeoutException e) {
                continue;
            } catch (IOException e) {
                if (running) {
                    System.err.println("gateway: dns receive failed: " + e.getMessage());
                }
                continue;
            }
            long start = System.nanoTime();
            byte[] query = Arrays.copyOf(packet.getData(), packet.getLength());
            String name;
            try {
                name = questionName(query);
            } catch (RuntimeException e) {
                name = null;
            }
            if (name == null) {
                reply(packet, formErr(query), "malformed query", false, start);
                continue;
            }
            boolean allowed = policy.decide(name, 443).allowed() || policy.decide(name, 80).allowed();
            if (!allowed) {
                reply(packet, nxdomain(query), name, false, start);
                continue;
            }
            byte[] answer = forward(query);
            if (answer == null) {
                reply(packet, servFail(query), name, false, start);
                continue;
            }
            try {
                socket.send(new DatagramPacket(answer, answer.length, packet.getAddress(), packet.getPort()));
            } catch (IOException e) {
                System.err.println("gateway: dns reply failed: " + e.getMessage());
            }
            audit.line("dns", actor, name, true, "resolved", answer.length, ms(start));
        }
    }

    private void reply(DatagramPacket to, byte[] payload, String name, boolean allowed, long start) {
        try {
            socket.send(new DatagramPacket(payload, payload.length, to.getAddress(), to.getPort()));
        } catch (IOException e) {
            System.err.println("gateway: dns reply failed: " + e.getMessage());
        }
        audit.line("dns", actor, name, allowed, allowed ? "resolved" : "not on the allowlist",
                payload.length, ms(start));
    }

    private byte[] forward(byte[] query) {
        try (DatagramSocket out = new DatagramSocket()) {
            out.setSoTimeout(3000);
            out.send(new DatagramPacket(query, query.length, upstream));
            byte[] buffer = new byte[MAX_PACKET];
            DatagramPacket answer = new DatagramPacket(buffer, buffer.length);
            out.receive(answer);
            return Arrays.copyOf(answer.getData(), answer.getLength());
        } catch (IOException e) {
            return null;
        }
    }

    /** Reads the first question; returns null when the packet is not a query this relay understands. */
    static String questionName(byte[] packet) {
        if (packet.length < 17) {
            return null;
        }
        int flags = ((packet[2] & 0xff) << 8) | (packet[3] & 0xff);
        if ((flags & 0x8000) != 0) {
            return null;   // a response, not a query
        }
        StringBuilder name = new StringBuilder();
        int i = 12;
        while (true) {
            if (i >= packet.length) {
                return null;
            }
            int len = packet[i++] & 0xff;
            if (len == 0) {
                break;
            }
            if (len > 63 || i + len > packet.length) {
                return null;
            }
            if (!name.isEmpty()) {
                name.append('.');
            }
            name.append(new String(packet, i, len, StandardCharsets.US_ASCII));
            i += len;
            if (name.length() > 253) {
                return null;
            }
        }
        return name.isEmpty() ? null : name.toString().toLowerCase(java.util.Locale.ROOT);
    }

    private static byte[] withRcode(byte[] query, int rcode) {
        byte[] out = Arrays.copyOf(query, Math.max(12, query.length));
        out[2] = (byte) ((out[2] & 0x01) | 0x80);          // QR = response, keep RD
        out[3] = (byte) ((out[3] & 0xf0) | (rcode & 0x0f)); // keep RA/opcode bits, set rcode
        out[6] = 0;                                          // ANCOUNT = 0
        out[7] = 0;
        return out;
    }

    private static byte[] nxdomain(byte[] query) {
        return withRcode(query, 3);
    }

    private static byte[] servFail(byte[] query) {
        return withRcode(query, 2);
    }

    private static byte[] formErr(byte[] query) {
        return withRcode(query, 1);
    }

    private static long ms(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }

    @Override
    public void close() {
        running = false;
        socket.close();
    }
}
