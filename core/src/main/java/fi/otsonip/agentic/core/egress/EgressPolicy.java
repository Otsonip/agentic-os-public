package fi.otsonip.agentic.core.egress;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What this process may talk to, decided before a socket is opened.
 *
 * <p>The rule is the same one the tool layer uses: <b>the model chooses names, never addresses</b>. An
 * integration declares {@code api.github.com:443} and the broker asks this policy whether that exact
 * host and port are allowed. There is no wildcard, no suffix match and no "default open": a policy
 * built from an empty list denies everything, which is the only safe default for a process that can be
 * driven by a model.
 *
 * <p>Hosts are compared after normalisation (case, one trailing dot, unicode to punycode, IPv6
 * brackets), because {@code API.GitHub.com.} and {@code api.github.com} are the same machine — but
 * {@code api.github.com.evil.com} is not, and neither is {@code https://api.github.com} smuggled in as
 * a "host". Anything that is not a bare hostname or IP literal is refused rather than repaired.
 *
 * <p>This is phase 1 of ADR-0009: host and port filtering, without TLS interception. It says where
 * traffic may go, not what it may say.
 */
public final class EgressPolicy {

    /**
     * One allowed destination. {@code source} is what to call it in an audit line (a provider name).
     *
     * <p>{@code scope} says <b>who</b> may use the rule: {@code broker} (a tool in the harness),
     * {@code sandbox} (a container through the gateway), or {@code both}. The default is {@code both}
     * for programmatic rules; the shipped file says {@code broker} explicitly, so a sandbox starts with
     * an empty allowlist and nothing is reachable until a human opens it.
     */
    public record Rule(String source, String host, int port, String note, String scope) {

        public Rule(String source, String host, int port, String note) {
            this(source, host, port, note, "both");
        }

        public Rule {
            if (host != null && host.contains("*")) {
                throw new IllegalArgumentException("wildcards are not supported — declare the exact host: "
                        + host);
            }
            host = normalise(host);
            if (host == null || host.isEmpty()) {
                throw new IllegalArgumentException("rule without a host"
                        + (source == null || source.isBlank() ? "" : " (" + source + ")"));
            }
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("rule with an impossible port: " + port
                        + (source == null || source.isBlank() ? "" : " (" + source + ")"));
            }
            source = source == null ? "" : source.trim();
            note = note == null ? "" : note.trim();
            scope = scope == null || scope.isBlank() ? "both" : scope.trim().toLowerCase(Locale.ROOT);
            if (!scope.equals("broker") && !scope.equals("sandbox") && !scope.equals("both")) {
                throw new IllegalArgumentException("rule scope must be broker, sandbox or both: " + scope);
            }
        }
    }

    public enum Verdict {
        ALLOW, DENY
    }

    /** Why a destination was allowed or refused; {@code rule} names the rule that matched, if any. */
    public record Decision(Verdict verdict, String host, int port, String rule, String reason) {

        public boolean allowed() {
            return verdict == Verdict.ALLOW;
        }
    }

    private final List<Rule> rules;

    private EgressPolicy(List<Rule> rules) {
        this.rules = List.copyOf(rules);
    }

    public static EgressPolicy of(List<Rule> rules) {
        return new EgressPolicy(rules == null ? List.of() : rules);
    }

    /** No rules, no traffic. */
    public static EgressPolicy denyAll() {
        return new EgressPolicy(List.of());
    }

    public List<Rule> rules() {
        return rules;
    }

    /**
     * The same rules, as one enforcer sees them. A sandbox view of a broker-only rule is empty on
     * purpose: the two enforcers share a file, not a permission set.
     */
    public EgressPolicy scoped(String scope) {
        List<Rule> kept = new ArrayList<>();
        for (Rule rule : rules) {
            if (rule.scope().equals(scope) || rule.scope().equals("both")) {
                kept.add(rule);
            }
        }
        return new EgressPolicy(kept);
    }

    public EgressPolicy broker() {
        return scoped("broker");
    }

    public EgressPolicy sandbox() {
        return scoped("sandbox");
    }

    public boolean allows(String host, int port) {
        return decide(host, port).allowed();
    }

    public Decision decide(String rawHost, int port) {
        String host = normalise(rawHost);
        if (host == null || host.isEmpty()) {
            return new Decision(Verdict.DENY, String.valueOf(rawHost), port, null, "not a host");
        }
        if (port < 1 || port > 65535) {
            return new Decision(Verdict.DENY, host, port, null, "no port");
        }
        for (Rule rule : rules) {
            if (rule.host().equals(host) && rule.port() == port) {
                return new Decision(Verdict.ALLOW, host, port, rule.source(),
                        "allowed by " + (rule.source().isEmpty() ? "the allowlist" : rule.source()));
            }
        }
        return new Decision(Verdict.DENY, host, port, null,
                "not on the allowlist (" + describe() + ")");
    }

    /** For a log line: what this policy would let through. Never includes anything secret. */
    public String describe() {
        if (rules.isEmpty()) {
            return "no destinations allowed";
        }
        List<String> parts = new ArrayList<>();
        for (Rule rule : rules) {
            parts.add(rule.host() + ":" + rule.port()
                    + (rule.source().isEmpty() ? "" : " (" + rule.source() + ")")
                    + (rule.scope().equals("both") ? "" : "/" + rule.scope()));
        }
        return String.join(", ", parts);
    }

    /**
     * A bare hostname or IP literal, lower-cased, without a trailing dot. Returns {@code null} for
     * anything else — a scheme, a path, userinfo, whitespace or a control character is not repaired into
     * something that looks valid, because the repair would be the vulnerability.
     */
    static String normalise(String raw) {
        if (raw == null) {
            return null;
        }
        // Control characters are refused before anything is trimmed: a host carrying "\r\n" is a
        // header-injection shape, and trimming it into something valid would let it through the policy.
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                return null;
            }
        }
        String host = raw.trim();   // spaces around a host are the only harmless whitespace
        if (host.isEmpty()) {
            return null;
        }
        if (host.startsWith("[") && host.endsWith("]") && host.length() > 2) {
            host = host.substring(1, host.length() - 1);   // [::1] -> ::1
        }
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (c < 0x21 || c == 0x7f) {
                return null;   // space, CR, LF, NUL: a header-injection shape, not a host
            }
            if (c == '/' || c == '@' || c == '\\' || c == '?' || c == '#' || c == '%') {
                return null;   // scheme, path, userinfo, query or escape smuggling
            }
        }
        host = host.toLowerCase(Locale.ROOT);
        while (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        if (host.isEmpty()) {
            return null;
        }
        if (!isAscii(host)) {
            try {
                host = java.net.IDN.toASCII(host).toLowerCase(Locale.ROOT);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        return host.matches("[a-z0-9._:-]+") ? host : null;
    }

    private static boolean isAscii(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 127) {
                return false;
            }
        }
        return true;
    }
}
