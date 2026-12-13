package fi.otsonip.agentic.core.gen.lua;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.lib.DebugLib;
import org.luaj.vm2.lib.jse.JsePlatform;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs one generated Lua module and turns its {@code build(ctx)} result into the same
 * {@link Surface} the JSON door produces.
 *
 * <p>This is the second door of ADR-0004 — and the last layer the model may write. Below it there is
 * nothing but this sandbox and the Java harness.
 *
 * <p>Containment, in the order it matters:
 * <ol>
 *   <li><b>No ambient authority.</b> {@code os}, {@code io}, {@code luajava}, {@code package},
 *       {@code require}, {@code dofile}, {@code loadfile}, {@code load} and {@code debug} are nil.</li>
 *   <li><b>Step budget.</b> A count hook aborts after {@value #MAX_STEPS} instructions, so
 *       {@code while true do end} fails in milliseconds instead of hanging the request thread.</li>
 *   <li><b>Shape check.</b> The returned table must convert to a Surface with a root and components;
 *       anything else is a rejected version, never a half-rendered screen.</li>
 * </ol>
 *
 * <p>The producer does not validate props — that stays with {@code UiValidator}, so both doors hit
 * exactly the same gate.
 */
public final class LuaSurfaceProducer {

    /** Roughly 0.2–2 ms of interpreted work; generous for a view tree, fatal for a loop. */
    public static final int MAX_STEPS = 200_000;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Set<String> FORBIDDEN = Set.of(
            "os", "io", "luajava", "package", "require", "dofile", "loadfile", "load", "debug");

    public record Result(boolean ok, Surface surface, List<String> errors) {
        static Result pass(Surface surface) {
            return new Result(true, surface, List.of());
        }

        static Result fail(String message) {
            return new Result(false, null, List.of(message));
        }
    }

    /** The state after one UI event, or the reason it was refused. */
    public record EventResult(boolean ok, Map<String, Object> state, List<String> errors) {
        static EventResult pass(Map<String, Object> state) {
            return new EventResult(true, state, List.of());
        }

        static EventResult fail(String message) {
            return new EventResult(false, Map.of(), List.of(message));
        }
    }

    public Result build(String viewId, String source, Map<?, ?> state) {
        Prepared prepared;
        try {
            prepared = prepare(viewId, source, state);
        } catch (LuaError e) {
            return Result.fail("lua: " + firstLine(e.getMessage()));
        }
        LuaValue module = prepared.module();
        LuaValue ctx = prepared.ctx();

        final LuaValue mod = module;
        LuaValue tree;
        try {
            tree = mod.get("build").call(ctx);
        } catch (LuaError e) {
            return Result.fail("lua: " + firstLine(e.getMessage()));
        } catch (StackOverflowError e) {
            return Result.fail("lua: recursion too deep");
        }

        if (!tree.istable()) {
            return Result.fail("lua: build(ctx) must return a table");
        }

        Map<String, Object> raw;
        try {
            Object converted = toJava(tree, 0);
            if (!(converted instanceof Map<?, ?> m)) {
                return Result.fail("lua: build(ctx) must return a table");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> typed = (Map<String, Object>) m;
            raw = typed;
        } catch (LuaError e) {
            return Result.fail("lua: " + e.getMessage());
        }

        raw.putIfAbsent("schemaVersion", "1.0");
        raw.putIfAbsent("surfaceId", viewId == null ? "view" : viewId);
        if (raw.get("root") == null || !(raw.get("components") instanceof Map<?, ?>)) {
            return Result.fail("lua: surface needs a root id and a components table");
        }
        normalise(raw);
        try {
            Surface surface = MAPPER.convertValue(raw, Surface.class);
            return Result.pass(surface);
        } catch (IllegalArgumentException e) {
            return Result.fail("lua: surface shape: " + e.getMessage());
        }
    }

    /**
     * Lua cannot distinguish an empty list from an empty map — both are {@code {}}. The protocol can:
     * {@code children} is always a list and {@code props} always a map, so an author who writes
     * {@code children = {}} gets an empty list rather than a deserialization error.
     */
    @SuppressWarnings("unchecked")
    private static void normalise(Map<String, Object> raw) {
        Object comps = raw.get("components");
        if (!(comps instanceof Map<?, ?> components)) {
            return;
        }
        for (var entry : components.entrySet()) {
            if (!(entry.getValue() instanceof Map<?, ?> c)) {
                continue;
            }
            Map<String, Object> component = (Map<String, Object>) c;
            // The protocol keys components by id and repeats it inside; Lua authors should not have
            // to write it twice, so the key wins when the field is missing.
            component.putIfAbsent("id", String.valueOf(entry.getKey()));
            Object children = component.get("children");
            if (children == null || (children instanceof Map<?, ?> m && m.isEmpty())) {
                component.put("children", new ArrayList<>());
            } else if (children instanceof Map<?, ?> m) {
                // a numeric-keyed table that the converter kept as a map
                List<Object> list = new ArrayList<>();
                for (int i = 1; m.containsKey(String.valueOf(i)); i++) {
                    list.add(m.get(String.valueOf(i)));
                }
                component.put("children", list);
            }
            Object props = component.get("props");
            if (props == null) {
                component.put("props", new LinkedHashMap<>());
            }
        }
    }

    // ------------------------------------------------------------------ sandbox

    private record Prepared(LuaValue module, LuaValue ctx) {
    }

    private Prepared prepare(String viewId, String source, Map<?, ?> state) {
        if (source == null || source.isBlank()) {
            throw new LuaError("empty Lua module");
        }
        Globals globals = sandbox();
        LuaTable ctx = new LuaTable();
        ctx.set("viewId", LuaValue.valueOf(viewId == null ? "view" : viewId));
        ctx.set("state", toLua(state == null ? Map.of() : state, 0));
        LuaValue module = globals.load(source, "@" + (viewId == null ? "view" : viewId) + ".lua").call();
        if (!module.istable() || !module.get("build").isfunction()) {
            throw new LuaError("module must return a table with build(ctx)");
        }
        return new Prepared(module, ctx);
    }

    /**
     * Runs {@code on_event(ctx, event)} and returns the next state. A module without the hook is not
     * an error: the event simply has no effect, which is the honest answer for a static view.
     */
    public EventResult handleEvent(String viewId, String source, Map<?, ?> state, Map<?, ?> event) {
        Prepared prepared;
        try {
            prepared = prepare(viewId, source, state);
        } catch (LuaError e) {
            return EventResult.fail("lua: " + firstLine(e.getMessage()));
        }
        LuaValue onEvent = prepared.module().get("on_event");
        if (!onEvent.isfunction()) {
            return EventResult.pass(state == null ? Map.of() : toStringMap(state));
        }

        LuaTable eventTable = new LuaTable();
        if (event != null) {
            for (var e : event.entrySet()) {
                eventTable.set(String.valueOf(e.getKey()), toLua(e.getValue(), 1));
            }
        }
        LuaValue next;
        try {
            next = onEvent.call(prepared.ctx(), eventTable);
        } catch (LuaError e) {
            return EventResult.fail("lua: " + firstLine(e.getMessage()));
        }
        if (next.isnil()) {
            return EventResult.pass(state == null ? Map.of() : toStringMap(state));
        }
        if (!next.istable()) {
            return EventResult.fail("lua: on_event must return a state table");
        }
        try {
            Object converted = toJava(next, 0);
            if (!(converted instanceof Map<?, ?> m)) {
                return EventResult.fail("lua: on_event must return a state table");
            }
            return EventResult.pass(toStringMap(m));
        } catch (LuaError e) {
            return EventResult.fail("lua: " + firstLine(e.getMessage()));
        }
    }

    private static Map<String, Object> toStringMap(Map<?, ?> raw) {
        var out = new LinkedHashMap<String, Object>();
        raw.forEach((k, v) -> out.put(String.valueOf(k), v));
        return out;
    }

    /**
     * LuaJ checks the step budget through {@link DebugLib#onInstruction}, once per instruction.
     * Installing a counting subclass is the only supported way to bound interpreter work — a
     * timeout thread cannot stop a tight loop, it can only abandon it.
     */
    static final class StepBudget extends DebugLib {
        private final int max;
        private int steps;

        StepBudget(int max) {
            this.max = max;
        }

        @Override
        public void onInstruction(int pc, Varargs v, int top) {
            if (++steps > max) {
                throw new LuaError("step budget exceeded (" + max + " instructions)");
            }
            super.onInstruction(pc, v, top);
        }
    }

    private static Globals sandbox() {
        Globals g = JsePlatform.standardGlobals();
        new StepBudget(MAX_STEPS).call(g, g);
        // Strip after installing: the module must not be able to raise its own budget.
        for (String name : FORBIDDEN) {
            g.set(name, LuaValue.NIL);
        }
        g.set("collectgarbage", LuaValue.NIL);
        return g;
    }

    private static String firstLine(String message) {
        if (message == null) {
            return "error";
        }
        int nl = message.indexOf('\n');
        return nl < 0 ? message : message.substring(0, nl);
    }

    // ------------------------------------------------------------------ conversion

    static LuaValue toLua(Object value, int depth) {
        if (depth > 24 || value == null) {
            return LuaValue.NIL;
        }
        if (value instanceof Boolean b) {
            return LuaValue.valueOf(b);
        }
        if (value instanceof Number n) {
            return LuaValue.valueOf(n.doubleValue());
        }
        if (value instanceof String s) {
            return LuaValue.valueOf(s);
        }
        if (value instanceof Map<?, ?> map) {
            LuaTable t = new LuaTable();
            for (var e : map.entrySet()) {
                t.set(String.valueOf(e.getKey()), toLua(e.getValue(), depth + 1));
            }
            return t;
        }
        if (value instanceof Iterable<?> list) {
            LuaTable t = new LuaTable();
            int i = 1;
            for (Object o : list) {
                t.set(i++, toLua(o, depth + 1));
            }
            return t;
        }
        return LuaValue.valueOf(String.valueOf(value));
    }

    static Object toJava(LuaValue value, int depth) {
        if (depth > 32) {
            throw new LuaError("structure too deep");
        }
        if (value.isnil()) {
            return null;
        }
        if (value.isboolean()) {
            return value.toboolean();
        }
        if (value.isnumber()) {
            return value.isint() ? (Object) value.toint() : (Object) value.todouble();
        }
        if (value.isstring()) {
            return value.tojstring();
        }
        if (!value.istable()) {
            return value.tojstring();
        }
        // Array if 1..n are all present and nothing else; otherwise a map. Deterministic either way.
        boolean array = value.get(1).isnil() ? false : true;
        if (array) {
            int n = 0;
            while (!value.get(n + 1).isnil()) {
                n++;
                if (n > 5_000) {
                    throw new LuaError("list longer than 5000 items");
                }
            }
            var out = new ArrayList<>(n);
            for (int i = 1; i <= n; i++) {
                out.add(toJava(value.get(i), depth + 1));
            }
            return out;
        }
        var out = new LinkedHashMap<String, Object>();
        LuaValue k = LuaValue.NIL;
        while (true) {
            Varargs next = value.next(k);
            k = next.arg1();
            if (k.isnil()) {
                break;
            }
            out.put(k.tojstring(), toJava(next.arg(2), depth + 1));
        }
        return out;
    }
}
