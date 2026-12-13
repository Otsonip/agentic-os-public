package fi.otsonip.agentic.gateway;

import fi.otsonip.agentic.core.egress.EgressPolicy;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The only way out of a sandbox: CONNECT for TLS, absolute-form for plain HTTP, and nothing else.
 *
 * <p>Order matters and is the whole design: <b>token → allowlist → SSRF → connect</b>. A request that
 * fails any step gets a status code, an audit line, and no socket. There is no code path here that
 * dials first and asks later.
 *
 * <p>Phase 1 does not decrypt TLS (ADR-0009), so it can say <i>where</i> a connection goes, not what it
 * says. That limit is stated in the manual rather than papered over.
 */
public final class ProxyServer implements AutoCloseable {

    public record Config(String bind, int port, EgressPolicy policy, TokenVerifier tokens, Path auditFile,
                         boolean allowLoopback, int connectTimeoutMs, int idleMs,
                         fi.otsonip.agentic.core.egress.EgressGrants grants) {

        /** No time-boxed grants: the allowlist alone. */
        public Config(String bind, int port, EgressPolicy policy, TokenVerifier tokens, Path auditFile,
                      boolean allowLoopback, int connectTimeoutMs, int idleMs) {
            this(bind, port, policy, tokens, auditFile, allowLoopback, connectTimeoutMs, idleMs, null);
        }

        public static Config of(EgressPolicy policy, TokenVerifier tokens, Path auditFile) {
            return new Config("127.0.0.1", 0, policy, tokens, auditFile, false, 5000, 60_000);
        }
    }

    private static final int MAX_HEADER_BYTES = 16 * 1024;

    private final Config config;
    private final SsrfGuard guard;
    private final EgressAudit audit;
    private final PolicySource source;
    private ServerSocket server;
    private volatile boolean running;

    public ProxyServer(Config config) {
        this.config = config;
        this.guard = new SsrfGuard(config.allowLoopback());
        this.audit = new EgressAudit(config.auditFile());
        this.source = new PolicySource(config.policy(), config.grants());
    }

    /** Binds and starts accepting; returns the port actually bound (0 in the config means ephemeral). */
    public int start() throws IOException {
        server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(config.bind(), config.port()));
        running = true;
        Thread.ofVirtual().name("gateway-accept").start(this::acceptLoop);
        return server.getLocalPort();
    }

    public int port() {
        return server == null ? -1 : server.getLocalPort();
    }

    /** The policy in force right now: the allowlist plus any unexpired grants. */
    public EgressPolicy policy() {
        return source.current();
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket client = server.accept();
                Thread.ofVirtual().start(() -> handle(client));
            } catch (IOException e) {
                if (running) {
                    System.err.println("gateway: accept failed: " + e.getMessage());
                }
            }
        }
    }

    private void handle(Socket client) {
        long start = System.nanoTime();
        AtomicLong bytes = new AtomicLong();
        String actor = "anon";
        String target = "-";
        try (client) {
            client.setSoTimeout(config.idleMs());
            InputStream in = new BufferedInputStream(client.getInputStream());
            OutputStream out = client.getOutputStream();

            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isBlank()) {
                return;
            }
            String[] parts = requestLine.split(" ");
            if (parts.length < 3) {
                respond(out, "400 Bad Request", "malformed request line");
                audit.line(actor, "-", false, "malformed request line", 0, ms(start));
                return;
            }
            Map<String, String> headers = readHeaders(in);
            String method = parts[0].toUpperCase(Locale.ROOT);

            Optional<String> verified = config.tokens().verify(headers.get("proxy-authorization"), null);
            if (verified.isEmpty()) {
                respond(out, "407 Proxy Authentication Required",
                        "this proxy needs a per-sandbox token",
                        "Proxy-Authenticate: Basic realm=\"agentic-os\"");
                audit.line(actor, "-", false, "no or bad proxy token", 0, ms(start));
                return;
            }
            actor = verified.get();

            if ("CONNECT".equals(method)) {
                String hostPort = parts[1];
                int colon = hostPort.lastIndexOf(':');
                if (colon < 0) {
                    respond(out, "400 Bad Request", "CONNECT needs host:port");
                    audit.line(actor, hostPort, false, "CONNECT without port", 0, ms(start));
                    return;
                }
                String host = stripBrackets(hostPort.substring(0, colon));
                int port = parsePort(hostPort.substring(colon + 1));
                target = host + ":" + port;
                tunnel(client, in, out, host, port, actor, start, bytes);
                return;
            }

            if (parts[1].startsWith("http://")) {
                forwardPlainHttp(client, in, out, method, parts[1], parts[2], headers, actor, start, bytes);
                return;
            }

            respond(out, "400 Bad Request",
                    "only CONNECT and absolute-form http:// requests are proxied");
            audit.line(actor, parts[1], false, "unsupported request form", 0, ms(start));
        } catch (IOException e) {
            audit.line(actor, target, false, "io: " + e.getMessage(), bytes.get(), ms(start));
        }
    }

    private void tunnel(Socket client, InputStream in, OutputStream out, String host, int port,
                        String actor, long start, AtomicLong bytes) throws IOException {
        EgressPolicy.Decision decision = source.current().decide(host, port);
        if (!decision.allowed()) {
            respond(out, "403 Forbidden", "egress denied: " + host + ":" + port + " — " + decision.reason());
            audit.line(actor, host + ":" + port, false, decision.reason(), 0, ms(start));
            return;
        }
        SsrfGuard.Verdict safe = guard.resolve(host, port);
        if (!safe.allowed()) {
            respond(out, "403 Forbidden", "egress denied: " + safe.reason());
            audit.line(actor, host + ":" + port, false, safe.reason(), 0, ms(start));
            return;
        }
        try (Socket upstream = new Socket()) {
            upstream.connect(new InetSocketAddress(safe.address(), port), config.connectTimeoutMs());
            upstream.setSoTimeout(config.idleMs());
            out.write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            out.flush();
            pump(client, in, upstream, bytes);
            audit.line(actor, host + ":" + port, true, "tunnelled", bytes.get(), ms(start));
        } catch (IOException e) {
            respond(out, "502 Bad Gateway", "connect failed: " + e.getMessage());
            audit.line(actor, host + ":" + port, false, "connect failed", bytes.get(), ms(start));
        }
    }

    private void forwardPlainHttp(Socket client, InputStream in, OutputStream out, String method,
                                  String target, String version, Map<String, String> headers,
                                  String actor, long start, AtomicLong bytes) throws IOException {
        URI uri;
        try {
            uri = URI.create(target);
        } catch (IllegalArgumentException e) {
            respond(out, "400 Bad Request", "unparseable absolute URI");
            audit.line(actor, target, false, "unparseable absolute URI", 0, ms(start));
            return;
        }
        String host = uri.getHost();
        int port = uri.getPort() > 0 ? uri.getPort() : 80;
        EgressPolicy.Decision decision = source.current().decide(host, port);
        if (!decision.allowed()) {
            respond(out, "403 Forbidden", "egress denied: " + host + ":" + port + " — " + decision.reason());
            audit.line(actor, host + ":" + port, false, decision.reason(), 0, ms(start));
            return;
        }
        SsrfGuard.Verdict safe = guard.resolve(host, port);
        if (!safe.allowed()) {
            respond(out, "403 Forbidden", "egress denied: " + safe.reason());
            audit.line(actor, host + ":" + port, false, safe.reason(), 0, ms(start));
            return;
        }
        try (Socket upstream = new Socket()) {
            upstream.connect(new InetSocketAddress(safe.address(), port), config.connectTimeoutMs());
            upstream.setSoTimeout(config.idleMs());
            String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
            String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
            StringBuilder head = new StringBuilder(method).append(' ').append(path).append(query)
                    .append(' ').append(version).append("\r\n");
            boolean hostSent = false;
            for (Map.Entry<String, String> h : headers.entrySet()) {
                String name = h.getKey();
                if (name.startsWith("proxy-")) {
                    continue;   // never forward our own auth upstream
                }
                if ("host".equals(name)) {
                    hostSent = true;
                }
                head.append(h.getKey()).append(": ").append(h.getValue()).append("\r\n");
            }
            if (!hostSent) {
                head.append("Host: ").append(host).append("\r\n");
            }
            head.append("\r\n");
            upstream.getOutputStream().write(head.toString().getBytes(StandardCharsets.UTF_8));
            upstream.getOutputStream().flush();
            pump(client, in, upstream, bytes);
            audit.line(actor, host + ":" + port, true, "forwarded " + method + " " + path, bytes.get(),
                    ms(start));
        } catch (IOException e) {
            respond(out, "502 Bad Gateway", "connect failed: " + e.getMessage());
            audit.line(actor, host + ":" + port, false, "connect failed", bytes.get(), ms(start));
        }
    }

    /** Copies both directions until both are done, counting what actually moved. */
    private void pump(Socket client, InputStream clientIn, Socket upstream, AtomicLong bytes)
            throws IOException {
        InputStream upIn = upstream.getInputStream();
        OutputStream upOut = upstream.getOutputStream();
        OutputStream clientOut = client.getOutputStream();

        Thread up = Thread.ofVirtual().start(() -> copy(clientIn, upOut, bytes));
        copy(upIn, clientOut, bytes);
        try {
            up.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void copy(InputStream in, OutputStream out, AtomicLong bytes) {
        byte[] buffer = new byte[8192];
        try {
            int n;
            while ((n = in.read(buffer)) >= 0) {
                out.write(buffer, 0, n);
                out.flush();
                bytes.addAndGet(n);
            }
        } catch (SocketTimeoutException e) {
            // idle: close, the audit line says what happened
        } catch (IOException e) {
            // the other side closed; same
        } finally {
            try {
                out.close();
            } catch (IOException ignored) {
                // already closed
            }
        }
    }

    private static void respond(OutputStream out, String status, String body, String... extraHeaders)
            throws IOException {
        StringBuilder text = new StringBuilder("HTTP/1.1 ").append(status).append("\r\n");
        for (String header : extraHeaders) {
            text.append(header).append("\r\n");
        }
        text.append("Content-Type: text/plain; charset=utf-8\r\nConnection: close\r\n\r\n")
                .append(body).append('\n');
        out.write(text.toString().getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder line = new StringBuilder();
        int b;
        while ((b = in.read()) >= 0) {
            if (b == '\n') {
                return line.toString().replace("\r", "");
            }
            line.append((char) b);
            if (line.length() > MAX_HEADER_BYTES) {
                throw new IOException("request line too long");
            }
        }
        return line.isEmpty() ? null : line.toString();
    }

    private static Map<String, String> readHeaders(InputStream in) throws IOException {
        Map<String, String> headers = new LinkedHashMap<>();
        int total = 0;
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            total += line.length();
            if (total > MAX_HEADER_BYTES) {
                throw new IOException("headers too large");
            }
            int colon = line.indexOf(':');
            if (colon > 0) {
                headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT),
                        line.substring(colon + 1).trim());
            }
        }
        return headers;
    }

    private static String stripBrackets(String host) {
        return host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
    }

    private static int parsePort(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static long ms(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    @Override
    public void close() {
        running = false;
        try {
            if (server != null) {
                server.close();
            }
        } catch (IOException ignored) {
            // closing a listener twice is not an error
        }
    }
}
