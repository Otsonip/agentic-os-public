package fi.otsonip.agentic.gateway;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * The gateway resolves a name once and connects to <b>that</b> address, so a DNS answer cannot change
 * between "is it allowed" and "connect to it".
 *
 * <p>Independently of the allowlist, private, loopback, link-local, multicast and the cloud metadata
 * address are refused: an allowlist entry is a name a human reviewed, and it must not be able to point
 * at the machine the gateway runs on, or at {@code 169.254.169.254}.
 */
public final class SsrfGuard {

    public record Verdict(boolean allowed, InetAddress address, String reason) {
    }

    private final boolean allowLoopback;

    public SsrfGuard(boolean allowLoopback) {
        this.allowLoopback = allowLoopback;
    }

    public Verdict resolve(String host, int port) {
        if (host == null || host.isBlank() || port < 1 || port > 65535) {
            return new Verdict(false, null, "no destination");
        }
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            return new Verdict(false, null, "does not resolve: " + host);
        }
        for (InetAddress address : addresses) {
            String refusal = refusal(address);
            if (refusal != null) {
                return new Verdict(false, null, refusal);
            }
        }
        return new Verdict(true, addresses[0], "ok");
    }

    private String refusal(InetAddress address) {
        if (address.isAnyLocalAddress()) {
            return "refused: wildcard address";
        }
        if (address.isLoopbackAddress()) {
            return allowLoopback ? null : "refused: loopback (the harness itself)";
        }
        if (address.isLinkLocalAddress()) {
            return "refused: link-local (includes 169.254.169.254 metadata)";
        }
        if (address.isSiteLocalAddress()) {
            return "refused: private range";
        }
        if (address.isMulticastAddress()) {
            return "refused: multicast";
        }
        byte[] b = address.getAddress();
        if (b.length == 16 && (b[0] & 0xfe) == 0xfc) {
            return "refused: unique local (fc00::/7)";
        }
        return null;
    }
}
