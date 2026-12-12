package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * What the product knows about itself, and can say without guessing.
 *
 * <p>The facts are a file (`self/agentic-os.json`), not prose in a prompt: a prompt drifts from the
 * product, and a model asked to describe itself without facts invents something plausible. The same
 * file feeds three places — the talk profile's short brief, the {@code self.describe} tool, and the
 * offer of a visual answer.
 *
 * <p>Numbers that change (test count, tool count) are deliberately not in the file. The tool reports
 * live values from the running system; the file holds only claims that are true by design.
 */
public final class SelfKnowledge {

    private static final Logger log = LoggerFactory.getLogger(SelfKnowledge.class);

    public record Visual(String graph, String title, String why, boolean structureOnly) {
    }

    private final String name;
    private final String oneLine;
    private final List<String> claims;
    private final List<String> capabilities;
    private final List<String> limits;
    private final List<Visual> visuals;

    private SelfKnowledge(String name, String oneLine, List<String> claims,
                          List<String> capabilities, List<String> limits, List<Visual> visuals) {
        this.name = name;
        this.oneLine = oneLine;
        this.claims = List.copyOf(claims);
        this.capabilities = List.copyOf(capabilities);
        this.limits = List.copyOf(limits);
        this.visuals = List.copyOf(visuals);
    }

    /** The shipped file; a missing or broken file yields an empty knowledge, never a crash. */
    public static SelfKnowledge bundled(ObjectMapper mapper) {
        try (InputStream in = SelfKnowledge.class.getResourceAsStream("/self/agentic-os.json")) {
            if (in == null) {
                log.warn("self/agentic-os.json is missing: the agent will not know what it is");
                return empty();
            }
            var root = mapper.readTree(in);
            List<Visual> visuals = new ArrayList<>();
            for (var v : root.path("visuals")) {
                visuals.add(new Visual(v.path("graph").asText(""),
                        v.path("title").asText(""), v.path("why").asText(""),
                        v.path("structureOnly").asBoolean(false)));
            }
            return new SelfKnowledge(
                    root.path("name").asText("agentic·os"),
                    root.path("oneLine").asText(""),
                    strings(root.path("claims")), strings(root.path("capabilities")),
                    strings(root.path("limits")), visuals);
        } catch (Exception e) {
            log.error("self knowledge could not be read: {}", e.toString());
            return empty();
        }
    }

    public static SelfKnowledge empty() {
        return new SelfKnowledge("agentic·os", "", List.of(), List.of(), List.of(), List.of());
    }

    private static List<String> strings(com.fasterxml.jackson.databind.JsonNode node) {
        List<String> out = new ArrayList<>();
        for (var child : node) {
            out.add(child.asText());
        }
        return out;
    }

    /** Two or three sentences for the talk profile: enough to be right, short enough to obey. */
    public String brief() {
        if (oneLine.isBlank()) {
            return "";
        }
        return "What you are: " + oneLine + "\n"
                + "Three things that are always true here: " + String.join(" ", claims) + "\n"
                + "What you must not claim: " + String.join(" ", limits) + "\n"
                + "You can offer to show this as a view; the visuals you may offer are: "
                + String.join("; ", visuals.stream().map(v -> v.title() + " (graph '" + v.graph() + "')").toList())
                + ". Offer one in a sentence; do not build it unless the person asks.";
    }

    /** The tool payload: everything the file says, plus what the model may offer next. */
    public ObjectNode describe(ObjectMapper mapper) {
        ObjectNode root = mapper.createObjectNode();
        root.put("ok", true);
        root.put("name", name);
        root.put("oneLine", oneLine);
        ArrayNode c = root.putArray("claims");
        claims.forEach(c::add);
        ArrayNode cap = root.putArray("capabilities");
        capabilities.forEach(cap::add);
        ArrayNode lim = root.putArray("limits");
        limits.forEach(lim::add);
        ArrayNode vis = root.putArray("visuals");
        for (Visual v : visuals) {
            ObjectNode row = vis.addObject();
            row.put("graph", v.graph());
            row.put("title", v.title());
            row.put("why", v.why());
            row.put("how", "graph.load {\"name\":\"" + v.graph() + "\"} → simulate.run → ui.template {\"name\":\"scenario\"}");
        }
        return root;
    }

    /**
     * True when the graph is a picture of this system rather than a process that can be sampled.
     * A structure map has no duration distribution, so simulating it produces numbers about nothing
     * — which is why the tools refuse rather than let a template invent them.
     */
    public boolean structureOnly(String graphId) {
        return visuals.stream().anyMatch(v -> v.structureOnly() && v.graph().equals(graphId));
    }

    public List<Visual> visuals() {
        return visuals;
    }

    public boolean isEmpty() {
        return oneLine.isBlank();
    }
}
