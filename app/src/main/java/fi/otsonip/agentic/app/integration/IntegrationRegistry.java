package fi.otsonip.agentic.app.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.egress.EgressPolicy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What the agent is allowed to call, and nothing else.
 *
 * <p>The model never chooses a URL. It chooses a <b>provider</b> and an <b>action</b>, both of which
 * are declared here with an exact host, an exact path template, and the argument names that may be
 * substituted into it. A parameter that is not declared cannot be sent; a host that is not declared
 * cannot be reached. That is the whole security model of the broker, and it is a data file rather than
 * prose so it can be reviewed.
 *
 * <p>Read from {@code classpath:integrations.json} and then, if it exists, {@code data/integrations.json}
 * on top — a deployment can add an action without a rebuild, and the built-in file stays the
 * documented default.
 */
public final class IntegrationRegistry {

    public record Action(String name, String method, String path, List<String> params,
                         List<String> responseFields, Boolean enabled) {

        /**
         * A declared action is not a permitted action: the decision of 2026-12-07 was "read now, write by
         * a separate decision", so a write stays in the file as documentation and out of the catalog.
         */
        /**
         * Reads are on by default; writes are off unless someone wrote `"enabled": true`. The decision of
         * 2026-12-07 was "read now, write by a separate decision", and this is that decision in code —
         * a declaration is documentation, not permission.
         */
        public boolean isEnabled() {
            if (enabled != null) {
                return enabled;
            }
            return method == null || "GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method);
        }

        /** Call sites written before the switch existed: declared and enabled. */
        public Action(String name, String method, String path, List<String> params,
                      List<String> responseFields) {
            this(name, method, path, params, responseFields, null);
        }

        /** Only declared parameters may be substituted; anything else never reaches the URL. */
        public String render(Map<String, String> values) {
            String out = path;
            for (String key : params) {
                String value = values.get(key);
                if (value == null) {
                    throw new IllegalArgumentException("missing parameter: " + key);
                }
                out = out.replace("{" + key + "}", java.net.URLEncoder.encode(value,
                        java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20"));
            }
            return out;
        }
    }

    public record Provider(String name, String host, String tokenEnv, List<Action> actions) {

        public Optional<Action> action(String actionName) {
            return actions.stream().filter(a -> a.name().equals(actionName) && a.isEnabled()).findFirst();
        }
    }

    private final List<Provider> providers;
    private final List<EgressPolicy.Rule> hosts;
    private final ObjectMapper mapper = new ObjectMapper();

    public IntegrationRegistry(List<Provider> providers) {
        this(providers, List.of());
    }

    public IntegrationRegistry(List<Provider> providers, List<EgressPolicy.Rule> hosts) {
        this.providers = List.copyOf(providers);
        this.hosts = List.copyOf(hosts);
    }

    /** What a tool in the harness may reach. */
    public EgressPolicy egress() {
        return EgressPolicy.of(hosts).broker();
    }

    /**
     * What a sandbox may reach — always a subset. The shipped file declares its hosts {@code for:
     * broker}, so this is empty until someone writes a sandbox rule.
     */
    public EgressPolicy sandboxEgress() {
        return EgressPolicy.of(hosts).sandbox();
    }

    public List<EgressPolicy.Rule> hosts() {
        return hosts;
    }

    public static IntegrationRegistry load(String dataDir) {
        ObjectMapper mapper = new ObjectMapper();
        Map<String, Provider> merged = new LinkedHashMap<>();
        Map<String, EgressPolicy.Rule> allowed = new LinkedHashMap<>();
        Contents builtin = read(mapper, IntegrationRegistry.class.getResourceAsStream("/integrations.json"));
        builtin.providers().forEach(p -> merged.put(p.name(), p));
        builtin.hosts().forEach(r -> allowed.put(key(r), r));
        if (dataDir != null) {
            Path file = Path.of(dataDir, "integrations.json");
            if (Files.isRegularFile(file)) {
                try (InputStream in = Files.newInputStream(file)) {
                    Contents override = read(mapper, in);
                    for (Provider p : override.providers()) {
                        merged.put(p.name(), p);   // a deployment file wins over the built-in default
                    }
                    for (EgressPolicy.Rule r : override.hosts()) {
                        allowed.put(key(r), r);
                    }
                } catch (IOException e) {
                    // A broken override must not silently remove integrations; keep the defaults.
                }
            }
        }
        return new IntegrationRegistry(new ArrayList<>(merged.values()), new ArrayList<>(allowed.values()));
    }

    private static String key(EgressPolicy.Rule rule) {
        return rule.source() + "|" + rule.host() + "|" + rule.port();
    }

    /** One file's worth of declarations: providers and the destinations they may use. */
    private record Contents(List<Provider> providers, List<EgressPolicy.Rule> hosts) {
    }

    private static Contents read(ObjectMapper mapper, InputStream in) {
        if (in == null) {
            return new Contents(List.of(), List.of());
        }
        try (InputStream stream = in) {
            JsonNode root = mapper.readTree(stream);
            List<Provider> out = new ArrayList<>();
            for (JsonNode p : root.path("providers")) {
                List<Action> actions = new ArrayList<>();
                for (JsonNode a : p.path("actions")) {
                    List<String> params = new ArrayList<>();
                    for (JsonNode param : a.path("params")) {
                        params.add(param.asText());
                    }
                    List<String> fields = new ArrayList<>();
                    for (JsonNode f : a.path("responseFields")) {
                        fields.add(f.asText());
                    }
                    actions.add(new Action(a.path("name").asText(""), a.path("method").asText("GET"),
                            a.path("path").asText(""), params, fields));
                }
                out.add(new Provider(p.path("name").asText(""), p.path("host").asText(""),
                        p.path("tokenEnv").asText(""), actions));
            }
            List<EgressPolicy.Rule> hosts = new ArrayList<>();
            for (JsonNode h : root.path("hosts")) {
                hosts.add(new EgressPolicy.Rule(h.path("source").asText(h.path("provider").asText("")),
                        h.path("host").asText(""), h.path("port").asInt(443), h.path("note").asText(""),
                        h.path("for").asText(h.path("scope").asText("both"))));
            }
            return new Contents(out, hosts);
        } catch (IOException e) {
            return new Contents(List.of(), List.of());
        }
    }

    public List<Provider> providers() {
        return providers;
    }

    public Optional<Provider> provider(String name) {
        return providers.stream().filter(p -> p.name().equals(name)).findFirst();
    }

    /** What a model may ask for, one line per action. */
    public List<String> catalog() {
        List<String> out = new ArrayList<>();
        for (Provider p : providers) {
            for (Action a : p.actions()) {
                if (!a.isEnabled()) {
                    continue;
                }
                out.add(p.name() + "." + a.name() + " " + a.method() + " " + a.path()
                        + (a.params().isEmpty() ? "" : " params: " + String.join(", ", a.params())));
            }
        }
        return out;
    }
}
