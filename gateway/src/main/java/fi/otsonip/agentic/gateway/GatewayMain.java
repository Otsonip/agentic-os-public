package fi.otsonip.agentic.gateway;

import fi.otsonip.agentic.core.egress.EgressPolicy;

import java.nio.file.Path;
import java.time.Duration;

/**
 * {@code --agentic.role=gateway}: the same repository, the same policy, a process whose only job is the
 * door.
 *
 * <pre>
 * java -cp ... fi.otsonip.agentic.gateway.GatewayMain \
 *   --gateway.bind=0.0.0.0 --gateway.port=3128 \
 *   --gateway.config=data/integrations.json --gateway.audit=data/egress-audit.log \
 *   --gateway.token=&lt;per-sandbox secret&gt;
 * </pre>
 *
 * <p>No Spring, no web server, no management endpoints: a proxy that can be asked about itself is a
 * proxy with more surface than it needs. A static token exists only so the spike can start; the app
 * issues per-sandbox tokens with an expiry.
 */
public final class GatewayMain {

    public static void main(String[] args) throws Exception {
        String bind = arg(args, "--gateway.bind", "0.0.0.0");
        int port = Integer.parseInt(arg(args, "--gateway.port", "3128"));
        String config = arg(args, "--gateway.config", "");
        String hosts = arg(args, "--gateway.hosts", "");
        String audit = arg(args, "--gateway.audit", "data/egress-audit.log");
        String token = arg(args, "--gateway.token", "");
        String grantsFile = arg(args, "--gateway.grants", "");
        boolean allowLoopback = Boolean.parseBoolean(arg(args, "--gateway.allow-loopback", "false"));
        String dnsBind = arg(args, "--gateway.dns", "");
        String dnsUpstream = arg(args, "--gateway.dns-upstream", "1.1.1.1:53");

        EgressPolicy policy = !hosts.isBlank()
                ? PolicyFile.parse(hosts)
                : config.isBlank() ? EgressPolicy.denyAll() : PolicyFile.load(Path.of(config));

        String secret = token;
        TokenVerifier verifier;
        if (token.isBlank()) {
            ProxyTokens tokens = new ProxyTokens();
            secret = tokens.issue(Duration.ofDays(365));
            verifier = tokens;
        } else {
            verifier = TokenVerifier.fixed(token);
        }

        var grants = grantsFile.isBlank() ? null
                : new fi.otsonip.agentic.core.egress.EgressGrants(Path.of(grantsFile));
        ProxyServer server = new ProxyServer(new ProxyServer.Config(bind, port, policy, verifier,
                Path.of(audit), allowLoopback, 5000, 60_000, grants));
        int bound = server.start();

        System.out.println("gateway: listening on " + bind + ":" + bound);
        System.out.println("gateway: egress: " + server.policy().describe()
                + (grants == null ? "" : " (+ grants from " + grantsFile + ")"));
        System.out.println("gateway: audit: " + audit);
        if (token.isBlank()) {
            System.out.println("gateway: phase-1 token (no expiry): " + secret);
        }
        if (!dnsBind.isBlank()) {
            java.net.InetSocketAddress upstream = endpoint(dnsUpstream, 53);
            String[] parts = dnsBind.split(":");
            DnsRelay dns = new DnsRelay(parts[0], parts.length > 1 ? Integer.parseInt(parts[1]) : 53,
                    policy, upstream, Path.of(audit), "dns");
            dns.start();
            System.out.println("gateway: dns on " + dnsBind + " -> " + upstream
                    + " (names not on the allowlist get NXDOMAIN, locally)");
            Runtime.getRuntime().addShutdownHook(new Thread(dns::close));
        }

        Runtime.getRuntime().addShutdownHook(new Thread(server::close));
        Thread.currentThread().join();
    }

    private static java.net.InetSocketAddress endpoint(String value, int fallbackPort) {
        String[] parts = value.split(":");
        int port = parts.length > 1 ? Integer.parseInt(parts[1].trim()) : fallbackPort;
        return new java.net.InetSocketAddress(parts[0].trim(), port);
    }

    private static String arg(String[] args, String name, String fallback) {
        for (String a : args) {
            if (a.startsWith(name + "=")) {
                return a.substring(name.length() + 1);
            }
        }
        return fallback;
    }
}
