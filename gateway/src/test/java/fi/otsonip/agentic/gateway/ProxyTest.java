package fi.otsonip.agentic.gateway;

import com.sun.net.httpserver.HttpServer;
import fi.otsonip.agentic.core.egress.EgressPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The proxy is the one component a sandbox can talk to, so every test here is about what it refuses.
 *
 * <p>Loopback is used as the destination because a test cannot reach the internet, so the guard is
 * switched on explicitly — and one test proves that with the switch off, the same rule is refused.
 */
class ProxyTest {

    private ProxyServer server;
    private ServerSocket echo;
    private HttpServer http;

    @AfterEach
    void stop() throws IOException {
        if (server != null) {
            server.close();
        }
        if (echo != null) {
            echo.close();
        }
        if (http != null) {
            http.stop(0);
        }
    }

    private record Fixture(ProxyServer proxy, int port, String secret, Path audit, AtomicInteger hits) {
    }

    private Fixture start(String allowCsv, boolean allowLoopback) throws IOException {
        echo = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        AtomicInteger hits = new AtomicInteger();
        Thread.ofVirtual().start(() -> {
            while (!echo.isClosed()) {
                try (Socket s = echo.accept()) {
                    hits.incrementAndGet();
                    s.getOutputStream().write("pong\n".getBytes(StandardCharsets.US_ASCII));
                    s.getOutputStream().flush();
                } catch (IOException e) {
                    return;
                }
            }
        });
        String csv = allowCsv.replace("PORT", String.valueOf(echo.getLocalPort()));
        ProxyTokens tokens = new ProxyTokens();
        String secret = tokens.issue(java.time.Duration.ofMinutes(5));
        Path audit = Files.createTempFile("egress-audit", ".log");
        EgressPolicy policy = PolicyFile.parse(csv);
        server = new ProxyServer(new ProxyServer.Config("127.0.0.1", 0, policy, tokens, audit,
                allowLoopback, 2000, 2000));
        int port = server.start();
        return new Fixture(server, port, secret, audit, hits);
    }

    /** The audit line for an allowed tunnel is written when it closes, so wait for it instead of racing. */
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

    /** The echo server counts on its own thread: a hit that already happened may not be counted yet. */
    private static int awaitHits(AtomicInteger hits, int expected) throws Exception {
        long deadline = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < deadline && hits.get() < expected) {
            Thread.sleep(20);
        }
        return hits.get();
    }

    private static String token(String secret) {
        return "Basic " + Base64.getEncoder().encodeToString(("sbx-1:" + secret).getBytes(StandardCharsets.UTF_8));
    }

    private static String exchange(int port, String request, String readUntil) throws IOException {
        try (Socket s = new Socket("127.0.0.1", port)) {
            s.setSoTimeout(4000);
            s.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            s.getOutputStream().flush();
            InputStream in = s.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
                String soFar = out.toString(StandardCharsets.US_ASCII);
                if (soFar.contains(readUntil)) {
                    break;
                }
            }
            return out.toString(StandardCharsets.US_ASCII);
        }
    }

    @Test
    void anAllowedTunnelPassesAndIsAudited() throws Exception {
        Fixture f = start("127.0.0.1:PORT", true);
        String head = "CONNECT 127.0.0.1:" + echo.getLocalPort() + " HTTP/1.1\r\nHost: x\r\n"
                + "Proxy-Authorization: " + token(f.secret()) + "\r\n\r\n";
        String response = exchange(f.port(), head, "200");
        assertTrue(response.startsWith("HTTP/1.1 200"), response);
        awaitHits(f.hits(), 1);
        String log = awaitLog(f.audit(), "verdict=allow");
        assertTrue(log.contains("verdict=allow"), log);
        assertTrue(log.contains("actor=sbx-1"), log);
    }

    @Test
    void aHostThatIsNotOnTheAllowlistIsRefusedAndNeverDialled() throws Exception {
        Fixture f = start("example.com:443", true);
        String head = "CONNECT 127.0.0.1:" + echo.getLocalPort() + " HTTP/1.1\r\n"
                + "Proxy-Authorization: " + token(f.secret()) + "\r\n\r\n";
        String response = exchange(f.port(), head, "403");
        assertTrue(response.startsWith("HTTP/1.1 403"), response);
        assertTrue(response.contains("egress denied"), response);
        assertEquals(0, f.hits().get(), "the destination must never be contacted");
        assertTrue(awaitLog(f.audit(), "verdict=deny").contains("verdict=deny"));
    }

    @Test
    void withoutATokenTheProxySaysSo() throws Exception {
        Fixture f = start("127.0.0.1:PORT", true);
        String head = "CONNECT 127.0.0.1:" + echo.getLocalPort() + " HTTP/1.1\r\n\r\n";
        String response = exchange(f.port(), head, "407");
        assertTrue(response.contains("407"), response);
        assertTrue(response.contains("Proxy-Authenticate: Basic"), response);
        assertEquals(0, f.hits().get());
    }

    @Test
    void aWrongTokenIsTheSameAsNoToken() throws Exception {
        Fixture f = start("127.0.0.1:PORT", true);
        String head = "CONNECT 127.0.0.1:" + echo.getLocalPort() + " HTTP/1.1\r\n"
                + "Proxy-Authorization: " + token("not-the-secret") + "\r\n\r\n";
        assertTrue(exchange(f.port(), head, "407").contains("407"));
        assertEquals(0, f.hits().get());
    }

    @Test
    void loopbackIsRefusedEvenWhenTheAllowlistNamesIt() throws Exception {
        // The rule says 127.0.0.1:PORT is fine. The guard says the harness itself is never a destination.
        Fixture f = start("127.0.0.1:PORT", false);
        String head = "CONNECT 127.0.0.1:" + echo.getLocalPort() + " HTTP/1.1\r\n"
                + "Proxy-Authorization: " + token(f.secret()) + "\r\n\r\n";
        String response = exchange(f.port(), head, "403");
        assertTrue(response.contains("loopback"), response);
        assertEquals(0, f.hits().get());
    }

    @Test
    void aPlainHttpAbsoluteRequestIsForwardedWithThePathOnly() throws Exception {
        http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        http.createContext("/hello", ex -> {
            byte[] body = ("method=" + ex.getRequestMethod() + " path=" + ex.getRequestURI().getPath()
                    + " auth=" + ex.getRequestHeaders().getFirst("Proxy-Authorization")).getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(body);
            }
        });
        http.start();
        int port = http.getAddress().getPort();

        ProxyTokens tokens = new ProxyTokens();
        String secret = tokens.issue(java.time.Duration.ofMinutes(5));
        Path audit = Files.createTempFile("egress-audit", ".log");
        server = new ProxyServer(new ProxyServer.Config("127.0.0.1", 0,
                PolicyFile.parse("127.0.0.1:" + port), tokens, audit, true, 2000, 2000));
        int proxyPort = server.start();

        String request = "GET http://127.0.0.1:" + port + "/hello HTTP/1.1\r\n"
                + "Host: 127.0.0.1:" + port + "\r\n"
                + "Proxy-Authorization: " + token(secret) + "\r\n"
                + "Connection: close\r\n\r\n";
        String response = exchange(proxyPort, request, "method=");
        assertTrue(response.contains("method=GET"), response);
        assertTrue(response.contains("path=/hello"), response);
        assertTrue(response.contains("auth=null"), "the proxy credential must not reach the origin: " + response);
    }

    @Test
    void anApprovedGrantOpensTheDoorForItsWindow(@TempDir Path dir) throws Exception {
        // The allowlist does not name the echo server; a grant written while the gateway runs does.
        echo = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        AtomicInteger hits = new AtomicInteger();
        Thread.ofVirtual().start(() -> {
            while (!echo.isClosed()) {
                try (Socket s = echo.accept()) {
                    hits.incrementAndGet();
                    s.getOutputStream().write("pong\n".getBytes(StandardCharsets.US_ASCII));
                } catch (IOException e) {
                    return;
                }
            }
        });
        Path grants = dir.resolve("egress-grants.json");
        Path audit = Files.createTempFile("egress-audit", ".log");
        ProxyTokens tokens = new ProxyTokens();
        String secret = tokens.issue(java.time.Duration.ofMinutes(5));
        int echoPort = echo.getLocalPort();
        server = new ProxyServer(new ProxyServer.Config("127.0.0.1", 0, PolicyFile.parse("example.com:443"),
                tokens, audit, true, 2000, 2000, new fi.otsonip.agentic.core.egress.EgressGrants(grants)));
        int port = server.start();

        String head = "CONNECT 127.0.0.1:" + echoPort + " HTTP/1.1\r\n"
                + "Proxy-Authorization: " + token(secret) + "\r\n\r\n";

        String before = exchange(port, head, "403");
        assertTrue(before.startsWith("HTTP/1.1 403"), before);
        assertEquals(0, hits.get());

        new fi.otsonip.agentic.core.egress.EgressGrants(grants)
                .add("127.0.0.1", echoPort, "sbx-1", java.time.Duration.ofMinutes(5), "juho", "the build needs it");

        String after = exchange(port, head, "200");
        assertTrue(after.startsWith("HTTP/1.1 200"), "a grant is in force without a restart: " + after);
        assertEquals(1, awaitHits(hits, 1), "the destination is actually contacted");
    }

    @Test
    void anUnsupportedRequestFormIsRefusedWith400() throws Exception {
        Fixture f = start("127.0.0.1:PORT", true);
        String response = exchange(f.port(), "GET /relative HTTP/1.1\r\n"
                + "Proxy-Authorization: " + token(f.secret()) + "\r\n\r\n", "400");
        assertTrue(response.startsWith("HTTP/1.1 400"), response);
    }

    @Test
    void aMalformedRequestLineIsRefused() throws Exception {
        Fixture f = start("127.0.0.1:PORT", true);
        assertTrue(exchange(f.port(), "NONSENSE\r\n\r\n", "400").startsWith("HTTP/1.1 400"),
                "a malformed line is refused before any token is looked at");
    }

    @Test
    void theGatewayReadsOnlySandboxRulesFromTheSharedFile() throws Exception {
        Path file = Files.createTempFile("integrations", ".json");
        Files.writeString(file, """
                { "providers": [],
                  "hosts": [
                    { "source": "github", "for": "broker",  "host": "api.github.com", "port": 443 },
                    { "source": "pypi",   "for": "sandbox", "host": "pypi.org",       "port": 443 },
                    { "source": "both",   "host": "example.com", "port": 443 }
                  ] }""");
        EgressPolicy policy = PolicyFile.load(file);
        assertFalse(policy.decide("api.github.com", 443).allowed(), "broker-only host must not open the door");
        assertTrue(policy.decide("pypi.org", 443).allowed());
        assertTrue(policy.decide("example.com", 443).allowed());
        assertEquals(2, policy.rules().size());
    }

    @Test
    void thePolicyIsTheSameObjectTheBrokerUses() throws Exception {
        EgressPolicy policy = PolicyFile.parse("api.github.com:443");
        assertEquals(1, policy.rules().size());
        assertTrue(policy.decide("api.github.com", 443).allowed());
        assertTrue(!policy.decide("api.github.com", 80).allowed());
        List<EgressPolicy.Rule> rules = policy.rules();
        assertEquals("api.github.com", rules.get(0).host());
    }
}
