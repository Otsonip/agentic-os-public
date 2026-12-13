package fi.otsonip.agentic.app.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.egress.EgressPolicy;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The only way out to an integration: one place that owns the token, the allowlist and the record.
 *
 * <p>Four rules, in order, and any of them can say no:
 *
 * <ol>
 *   <li><b>Declared, not requested.</b> The provider and action must exist in
 *       {@link IntegrationRegistry}; the model cannot invent a URL, and the URL is assembled here.</li>
 *   <li><b>Parameters are a closed set.</b> Only the names the action declares are accepted, and all
 *       of them are required — an unvalidated parameter is a path injection waiting to happen.</li>
 *   <li><b>The destination is on the allowlist.</b> The provider's host and port are checked against
 *       {@link EgressPolicy} before the token is read; a destination nobody declared is refused with
 *       {@code 403}, and the refusal is the audit line.</li>
 *   <li><b>The token never leaves.</b> It is attached to the outbound request and to nothing else: not
 *       the tool result, not the audit line, not an error message.</li>
 *   <li><b>Every call is recorded.</b> Provider, action, status, duration and size. Not the body, not
 *       the token — the record is for answering "what did it do", not for replaying traffic.</li>
 * </ol>
 */
public final class IntegrationBroker {

    /** The seam tests use; production passes the java.net.http implementation below. */
    public interface Transport {
        Response send(String method, String url, Map<String, String> headers, String body);
    }

    public record Response(int status, String body) {
    }

    private final IntegrationRegistry registry;
    private final EgressPolicy policy;
    private final Transport transport;
    private final Path auditFile;
    private final ObjectMapper mapper = new ObjectMapper();

    public IntegrationBroker(IntegrationRegistry registry, Transport transport, Path auditFile) {
        this(registry, transport, auditFile, registry.egress());
    }

    public IntegrationBroker(IntegrationRegistry registry, Transport transport, Path auditFile,
                             EgressPolicy policy) {
        this.registry = registry;
        this.transport = transport;
        this.auditFile = auditFile;
        this.policy = policy == null ? EgressPolicy.denyAll() : policy;
    }

    /** The allowlist this broker enforces — the same object a gateway would use. */
    public EgressPolicy policy() {
        return policy;
    }

    /** Resolves the token for a provider; env-var by default, a vault later. Never logged. */
    public interface Tokens {
        Optional<String> token(IntegrationRegistry.Provider provider);
    }

    public Tokens tokens = provider -> {
        String env = provider.tokenEnv();
        if (env == null || env.isBlank()) {
            return Optional.empty();
        }
        String value = System.getenv(env);
        return value == null || value.isBlank() ? Optional.empty() : Optional.of(value);
    };

    /** The registry this broker enforces — exposed so a tool can reject a read/write mismatch early. */
    public IntegrationRegistry registry() {
        return registry;
    }

    public record Call(boolean ok, int status, Map<String, Object> data, List<String> errors,
                       long ms, String provider, String action) {
    }

    public Call call(String providerName, String actionName, Map<String, String> params) {
        long start = System.nanoTime();
        List<String> errors = new ArrayList<>();
        var provider = registry.provider(providerName)
                .orElseGet(() -> {
                    errors.add("unknown provider: " + providerName
                            + " (known: " + registry.providers().stream().map(IntegrationRegistry.Provider::name).toList() + ")");
                    return null;
                });
        if (provider == null) {
            return new Call(false, 0, Map.of(), errors, ms(start), providerName, actionName);
        }
        var action = provider.action(actionName)
                .orElseGet(() -> {
                    errors.add("unknown action: " + actionName + " for " + providerName
                            + " (known: " + provider.actions().stream().map(IntegrationRegistry.Action::name).toList() + ")");
                    return null;
                });
        if (action == null) {
            return new Call(false, 0, Map.of(), errors, ms(start), providerName, actionName);
        }

        // Closed set of parameters, checked before anything is built.
        for (String required : action.params()) {
            if (params == null || params.get(required) == null || params.get(required).isBlank()) {
                errors.add("missing parameter: " + required);
            }
        }
        if (params != null) {
            for (String key : params.keySet()) {
                if (!action.params().contains(key)) {
                    errors.add("parameter not allowed: " + key);
                }
            }
        }
        if (!errors.isEmpty()) {
            audit(providerName, actionName, 0, 0, String.join("; ", errors));
            return new Call(false, 0, Map.of(), errors, ms(start), providerName, actionName);
        }

        // The allowlist is checked before the token is read and before any URL is assembled: a
        // destination that is not declared must fail as "not allowed", not as "no token".
        URI destination = null;
        try {
            destination = URI.create(provider.host());
        } catch (IllegalArgumentException e) {
            // handled by the decision below: a provider host that is not a URI allows nothing
        }
        int port = portOf(destination);
        String host = destination == null ? null : destination.getHost();
        EgressPolicy.Decision decision = policy.decide(host, port);
        if (!decision.allowed()) {
            errors.add("egress denied: " + (host == null ? provider.host() : host + ":" + port)
                    + " — " + decision.reason());
            audit(providerName, actionName, 0, 0, "egress denied " + decision.host() + ":" + port);
            return new Call(false, 403, Map.of(), errors, ms(start), providerName, actionName);
        }

        String token = tokens.token(provider).orElse(null);
        if (token == null) {
            errors.add("no token for " + providerName + ": set " + provider.tokenEnv()
                    + " (the model never sees it)");
            audit(providerName, actionName, 0, 0, "no token");
            return new Call(false, 0, Map.of(), errors, ms(start), providerName, actionName);
        }

        String url;
        try {
            url = provider.host() + action.render(params);
        } catch (IllegalArgumentException e) {
            errors.add(e.getMessage());
            return new Call(false, 0, Map.of(), errors, ms(start), providerName, actionName);
        }
        if (!url.startsWith(provider.host() + "/")) {
            // Defence in depth: the registry is data, and data can be edited badly.
            errors.add("refusing a URL outside " + provider.host());
            audit(providerName, actionName, 0, 0, "url outside host");
            return new Call(false, 0, Map.of(), errors, ms(start), providerName, actionName);
        }

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + token);
        headers.put("Accept", "application/vnd.github+json");
        headers.put("X-GitHub-Api-Version", "2022-11-28");
        headers.put("User-Agent", "agentic-os");
        String body = "POST".equals(action.method()) || "PATCH".equals(action.method())
                ? mapper.valueToTree(Map.of("title", params.getOrDefault("title", ""),
                        "body", params.getOrDefault("body", ""))).toString()
                : null;
        if (body != null) {
            headers.put("Content-Type", "application/json");
        }

        Response response;
        try {
            response = transport.send(action.method(), url, headers, body);
        } catch (RuntimeException e) {
            errors.add("transport failed: " + safe(e.getMessage()));
            audit(providerName, actionName, 0, 0, "transport failed");
            return new Call(false, 0, Map.of(), errors, ms(start), providerName, actionName);
        }

        Map<String, Object> data = sanitize(response.body(), action.responseFields());
        boolean ok = response.status() >= 200 && response.status() < 300;
        if (!ok) {
            errors.add("provider answered " + response.status());
        }
        audit(providerName, actionName, response.status(), response.body() == null ? 0 : response.body().length(),
                ok ? "ok" : "status " + response.status());
        return new Call(ok, response.status(), data, errors, ms(start), providerName, actionName);
    }

    private static int portOf(URI uri) {
        if (uri == null) {
            return 0;
        }
        if (uri.getPort() > 0) {
            return uri.getPort();
        }
        String scheme = uri.getScheme();
        if ("https".equalsIgnoreCase(scheme)) {
            return 443;
        }
        if ("http".equalsIgnoreCase(scheme)) {
            return 80;
        }
        return 0;
    }

    /**
     * Only the fields the action declared are returned to the model. An integration's response can
     * contain other people's names, tokens in URLs, and the whole shape of an account; the model gets
     * what the action promised and nothing else.
     */
    Map<String, Object> sanitize(String body, List<String> fields) {
        if (body == null || body.isBlank()) {
            return Map.of();
        }
        try {
            JsonNode root = mapper.readTree(body);
            Map<String, Object> out = new LinkedHashMap<>();
            if (root.isArray()) {
                List<Map<String, Object>> rows = new ArrayList<>();
                for (JsonNode node : root) {
                    rows.add(pick(node, fields));
                }
                out.put("items", rows);
                out.put("count", rows.size());
            } else {
                out.putAll(pick(root, fields));
            }
            return out;
        } catch (IOException e) {
            String text = body.length() > 400 ? body.substring(0, 400) : body;
            return Map.of("text", text);
        }
    }

    private static Map<String, Object> pick(JsonNode node, List<String> fields) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String field : fields) {
            JsonNode value = node;
            for (String part : field.split("\\.")) {
                value = value == null ? null : value.path(part);
            }
            if (value != null && !value.isMissingNode() && !value.isNull()) {
                out.put(field, value.isValueNode() ? value.asText() : value.toString());
            }
        }
        return out;
    }

    private void audit(String provider, String action, int status, int bytes, String note) {
        if (auditFile == null) {
            return;
        }
        try {
            Files.createDirectories(auditFile.getParent());
            Files.writeString(auditFile, Instant.now() + " " + provider + "." + action + " status=" + status
                    + " bytes=" + bytes + " " + note.replace('\n', ' ') + System.lineSeparator(),
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException e) {
            // The call already happened; a missing audit line is not a reason to lose the answer.
        }
    }

    private static long ms(long start) {
        return Math.round((System.nanoTime() - start) / 1_000_000.0);
    }

    private static String safe(String message) {
        return message == null ? "" : (message.length() > 160 ? message.substring(0, 160) : message);
    }

    /** Production transport: java.net.http, no redirects, no long hangs. */
    public static Transport httpTransport() {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        return (method, url, headers, body) -> {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(20));
            headers.forEach(builder::header);
            if (body == null) {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                builder.method(method, HttpRequest.BodyPublishers.ofString(body));
            }
            try {
                HttpResponse<String> response = client.send(builder.build(),
                        HttpResponse.BodyHandlers.ofString());
                return new Response(response.statusCode(), response.body());
            } catch (IOException e) {
                throw new IllegalStateException("network: " + e.getMessage(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted", e);
            }
        };
    }
}
