package fi.otsonip.agentic.core.registry;

import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Structural validation of a {@link Surface} before it is rendered.
 *
 * <p>Rules (all enforced, all reported together so the LLM can fix everything in one retry):
 * id/key agreement, known component types, children exist, child caps, acyclicity, depth and
 * size bounds, and per-type props schema validation. This is the deterministic gate behind the
 * TLA+ invariant "no surface is rendered unless it is well-formed".
 */
public final class UiValidator {

    public static final int MAX_COMPONENTS = 500;
    public static final int MAX_DEPTH = 24;

    private final ComponentRegistry registry;

    public UiValidator(ComponentRegistry registry) {
        this.registry = registry;
    }

    public record Result(boolean ok, List<String> errors) {
        public Result {
            errors = List.copyOf(errors);
        }

        public static Result pass() {
            return new Result(true, List.of());
        }

        public static Result failed(List<String> errors) {
            return new Result(false, errors);
        }

        public String message() {
            return ok ? "ok" : String.join("; ", errors);
        }
    }

    public Result validate(Surface surface) {
        List<String> errors = new ArrayList<>();
        if (surface == null) {
            return Result.failed(List.of("surface is null"));
        }
        if (surface.components().isEmpty()) {
            return Result.failed(List.of("surface has no components"));
        }
        if (surface.components().size() > MAX_COMPONENTS) {
            errors.add("too many components: " + surface.components().size() + " > " + MAX_COMPONENTS);
        }
        if (surface.root() == null || surface.root().isBlank()) {
            errors.add("root is missing");
        } else if (!surface.components().containsKey(surface.root())) {
            errors.add("root '" + surface.root() + "' is not a component id");
        }

        for (var e : surface.components().entrySet()) {
            Component c = e.getValue();
            if (c == null) {
                errors.add("component '" + e.getKey() + "' is null");
                continue;
            }
            if (c.id() == null || !c.id().equals(e.getKey())) {
                errors.add("component key '" + e.getKey() + "' does not match its id '" + c.id() + "'");
            }
            ComponentType type = registry.type(c.type()).orElse(null);
            if (type == null) {
                errors.add("component '" + c.id() + "' has unknown type '" + c.type() + "'");
                continue;
            }
            if (!type.acceptsChildren() && !c.children().isEmpty()) {
                errors.add("component '" + c.id() + "' (" + type.id() + ") does not accept children");
            }
            if (c.children().size() > type.maxChildren()) {
                errors.add("component '" + c.id() + "' has " + c.children().size()
                        + " children, max is " + type.maxChildren());
            }
            for (String child : c.children()) {
                if (child == null || !surface.components().containsKey(child)) {
                    errors.add("component '" + c.id() + "' references missing child '" + child + "'");
                }
            }
            if (errors.size() > 50) {
                return Result.failed(errors);
            }
            errors.addAll(registry.validateProps(c.type(), c.props()).stream()
                    .map(m -> "component '" + c.id() + "' props: " + m)
                    .toList());
        }

        if (surface.root() != null && surface.components().containsKey(surface.root())) {
            errors.addAll(checkTree(surface));
        }
        return errors.isEmpty() ? Result.pass() : Result.failed(errors);
    }

    private List<String> checkTree(Surface surface) {
        List<String> errors = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        Deque<Frame> stack = new ArrayDeque<>();
        stack.push(new Frame(surface.root(), 0));
        while (!stack.isEmpty()) {
            Frame f = stack.pop();
            if (f.depth > MAX_DEPTH) {
                errors.add("surface is deeper than " + MAX_DEPTH + " levels at '" + f.id + "'");
                continue;
            }
            Component c = surface.components().get(f.id);
            if (c == null) {
                continue;
            }
            if (!visited.add(f.id)) {
                errors.add("cycle or duplicate reference at component '" + f.id + "'");
                continue;
            }
            for (String child : c.children()) {
                stack.push(new Frame(child, f.depth + 1));
            }
        }
        Set<String> orphans = new HashSet<>(surface.components().keySet());
        orphans.removeAll(visited);
        orphans.remove(surface.root());
        if (!orphans.isEmpty()) {
            List<String> sorted = new ArrayList<>(orphans);
            sorted.sort(String::compareTo);
            errors.add("unreachable components from root: " + String.join(", ", sorted));
        }
        return errors;
    }

    private record Frame(String id, int depth) {
    }
}
