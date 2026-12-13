package fi.otsonip.agentic.core.protocol;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The generative-UI wire protocol.
 *
 * <p>An LLM never writes markup. It emits a {@link Surface}: a flat, id-keyed map of
 * {@link Component}s plus one root id. The app runtime validates the surface against the
 * component registry and renders it. Flat + keyed (instead of a nested tree) keeps patching
 * cheap, makes cycles structurally impossible to "accidentally" serialize, and lets a single
 * component be replaced without resending the whole tree.
 */
public final class UiProtocol {

    private UiProtocol() {
    }

    public static final String SCHEMA_VERSION = "1.0";

    /** A renderable screen. Immutable. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Surface(
            @JsonProperty("schemaVersion") String schemaVersion,
            @JsonProperty("surfaceId") String surfaceId,
            @JsonProperty("root") String root,
            @JsonProperty("components") Map<String, Component> components) {

        public Surface {
            schemaVersion = (schemaVersion == null || schemaVersion.isBlank()) ? SCHEMA_VERSION : schemaVersion;
            components = components == null ? Map.of() : Map.copyOf(components);
        }

        public static Surface empty(String surfaceId) {
            return new Surface(SCHEMA_VERSION, surfaceId, null, Map.of());
        }

        public Component component(String id) {
            return components.get(id);
        }

        /** Applies a patch and returns a new surface; the receiver is never mutated. */
        public Surface apply(Patch patch) {
            if (patch == null || patch.ops() == null || patch.ops().isEmpty()) {
                return this;
            }
            Map<String, Component> next = new LinkedHashMap<>(components);
            for (Op op : patch.ops()) {
                next = applyOp(next, op);
            }
            return new Surface(schemaVersion, patch.surfaceId() == null ? surfaceId : patch.surfaceId(), root, next);
        }

        private String resolveRoot(String candidate, Map<String, Component> map) {
            return candidate != null ? candidate : root;
        }

        private Map<String, Component> applyOp(Map<String, Component> map, Op op) {
            String kind = op.op() == null ? "" : op.op();
            Map<String, Component> next = new LinkedHashMap<>(map);
            switch (kind) {
                case "add", "replace" -> {
                    if (op.id() == null || op.id().isBlank()) {
                        throw new IllegalArgumentException("op '" + kind + "' requires an id");
                    }
                    if (op.type() == null || op.type().isBlank()) {
                        throw new IllegalArgumentException("op '" + kind + "' requires a type");
                    }
                    next.put(op.id(), new Component(op.id(), op.type(), op.props(), op.children()));
                }
                case "set_props" -> {
                    Component c = require(next, op.id());
                    Map<String, Object> merged = new LinkedHashMap<>(c.props());
                    if (op.props() != null) {
                        merged.putAll(op.props());
                    }
                    next.put(op.id(), new Component(c.id(), c.type(), merged, c.children()));
                }
                case "set_children" -> {
                    Component c = require(next, op.id());
                    next.put(op.id(), new Component(c.id(), c.type(), c.props(), op.children()));
                }
                case "remove" -> next.remove(op.id());
                default -> throw new IllegalArgumentException("unknown op: " + kind);
            }
            return next;
        }

        private static Component require(Map<String, Component> map, String id) {
            Component c = map.get(id);
            if (c == null) {
                throw new IllegalArgumentException("unknown component id: " + id);
            }
            return c;
        }
    }

    /** One node of the surface. {@code children} holds ids of other components. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Component(
            @JsonProperty("id") String id,
            @JsonProperty("type") String type,
            @JsonProperty("props") Map<String, Object> props,
            @JsonProperty("children") List<String> children) {

        public Component {
            props = props == null ? Map.of() : Map.copyOf(props);
            children = children == null ? List.of() : List.copyOf(children);
        }

        public static Component of(String id, String type) {
            return new Component(id, type, Map.of(), List.of());
        }

        public Component withProps(Map<String, Object> p) {
            return new Component(id, type, p, children);
        }
    }

    /** A delta against an existing surface. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Patch(
            @JsonProperty("surfaceId") String surfaceId,
            @JsonProperty("ops") List<Op> ops) {

        public Patch {
            ops = ops == null ? List.of() : List.copyOf(ops);
        }
    }

    /**
     * One patch operation.
     * <ul>
     *   <li>{@code add} / {@code replace}: id + type [+ props] [+ children]</li>
     *   <li>{@code set_props}: id + props (merged)</li>
     *   <li>{@code set_children}: id + children</li>
     *   <li>{@code remove}: id</li>
     * </ul>
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Op(
            @JsonProperty("op") String op,
            @JsonProperty("id") String id,
            @JsonProperty("type") String type,
            @JsonProperty("props") Map<String, Object> props,
            @JsonProperty("children") List<String> children) {

        public Op {
            props = props == null ? Map.of() : Map.copyOf(props);
            children = children == null ? List.of() : List.copyOf(children);
        }
    }

    /** Flattens a surface into render order (depth-first, parents before children). */
    public static List<Component> flatten(Surface surface) {
        List<Component> out = new ArrayList<>();
        if (surface == null || surface.root() == null) {
            return out;
        }
        walk(surface, surface.root(), out, new java.util.HashSet<>(), 0);
        return out;
    }

    private static void walk(Surface s, String id, List<Component> out, java.util.Set<String> seen, int depth) {
        if (id == null || depth > 64 || !seen.add(id)) {
            return;
        }
        Component c = s.components().get(id);
        if (c == null) {
            return;
        }
        out.add(c);
        for (String child : c.children()) {
            walk(s, child, out, seen, depth + 1);
        }
    }
}
