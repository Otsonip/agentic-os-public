package fi.otsonip.agentic.app.render;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Live data bindings: the only way a component's props can show something that changes.
 *
 * <p>A surface is a static JSON document emitted by the agent. Numbers that must move when a
 * slider moves are written as {@code "$metrics.p50"} instead of a literal, and resolved here at
 * render time. That keeps the model's job declarative ("show the P90") and keeps the numbers
 * coming from the deterministic simulator, never from the model's imagination.
 */
public final class Bindings {

    private final Map<String, Object> values;

    private Bindings(Map<String, Object> values) {
        this.values = values;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static Bindings empty() {
        return new Bindings(Map.of());
    }

    public Object get(String key) {
        return values.get(key);
    }

    public Map<String, Object> all() {
        return values;
    }

    /**
     * Resolves {@code "$key"} strings, recursively through maps and lists.
     * Unknown keys resolve to the literal string minus the {@code $} so a typo is visible
     * in the UI instead of silently rendering an empty box.
     */
    public Object resolve(Object value) {
        if (value instanceof String s && s.startsWith("$")) {
            Object v = values.get(s.substring(1));
            return v != null ? v : "?" + s.substring(1);
        }
        if (value instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (var e : m.entrySet()) {
                out.put(String.valueOf(e.getKey()), resolve(e.getValue()));
            }
            return out;
        }
        if (value instanceof List<?> l) {
            List<Object> out = new ArrayList<>(l.size());
            for (Object o : l) {
                out.add(resolve(o));
            }
            return out;
        }
        return value;
    }

    public String string(String key, String fallback) {
        Object v = values.get(key);
        return v == null ? fallback : String.valueOf(v);
    }

    public Number number(String key) {
        Object v = values.get(key);
        return v instanceof Number n ? n : null;
    }

    public static final class Builder {
        private final Map<String, Object> values = new LinkedHashMap<>();

        public Builder put(String key, Object value) {
            values.put(key, value);
            return this;
        }

        public Builder putAll(Map<String, ?> map) {
            values.putAll(map);
            return this;
        }

        public Bindings build() {
            return new Bindings(Map.copyOf(values));
        }
    }
}
