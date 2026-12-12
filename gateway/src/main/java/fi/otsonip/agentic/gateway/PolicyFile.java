package fi.otsonip.agentic.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.egress.EgressPolicy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The gateway reads the same {@code hosts} section as the broker, from the same file.
 *
 * <p>Two enforcers, one list: if the sandbox may reach a host that a tool may not, that difference is a
 * decision someone made in this file, not a drift between two code paths.
 */
public final class PolicyFile {

    private PolicyFile() {
    }

    public static EgressPolicy load(Path file) throws IOException {
        JsonNode root = new ObjectMapper().readTree(Files.readString(file));
        List<EgressPolicy.Rule> rules = new ArrayList<>();
        for (JsonNode h : root.path("hosts")) {
            rules.add(new EgressPolicy.Rule(h.path("source").asText("gateway"),
                    h.path("host").asText(""), h.path("port").asInt(443), h.path("note").asText(""),
                    h.path("for").asText(h.path("scope").asText("both"))));
        }
        // The gateway is the sandbox's door: a rule written for the broker is not a sandbox permission.
        return EgressPolicy.of(rules).sandbox();
    }

    /** {@code host:port,host:port} — for a spike where there is no file yet. */
    public static EgressPolicy parse(String csv) {
        List<EgressPolicy.Rule> rules = new ArrayList<>();
        if (csv == null || csv.isBlank()) {
            return EgressPolicy.of(rules);
        }
        for (String item : csv.split(",")) {
            String s = item.trim();
            if (s.isEmpty()) {
                continue;
            }
            int colon = s.lastIndexOf(':');
            if (colon < 0) {
                rules.add(new EgressPolicy.Rule("cli", s, 443, ""));
            } else {
                rules.add(new EgressPolicy.Rule("cli", s.substring(0, colon),
                        Integer.parseInt(s.substring(colon + 1).trim()), ""));
            }
        }
        return EgressPolicy.of(rules);
    }
}
