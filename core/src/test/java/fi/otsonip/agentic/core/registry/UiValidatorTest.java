package fi.otsonip.agentic.core.registry;

import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Op;
import fi.otsonip.agentic.core.protocol.UiProtocol.Patch;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UiValidatorTest {

    private final ComponentRegistry registry = ComponentRegistry.standard();
    private final UiValidator validator = new UiValidator(registry);

    private static Map<String, Component> map(Component... cs) {
        Map<String, Component> m = new LinkedHashMap<>();
        for (Component c : cs) {
            m.put(c.id(), c);
        }
        return m;
    }

    @Test
    void acceptsCardWithText() {
        Surface s = new Surface("1.0", "s1", "card", map(
                new Component("card", "Card", Map.of("title", "Case"), List.of("t1")),
                new Component("t1", "Text", Map.of("value", "hello"), List.of())));
        assertTrue(validator.validate(s).ok(), validator.validate(s).message());
    }

    @Test
    void rejectsUnknownType() {
        Surface s = new Surface("1.0", "s1", "x", map(
                new Component("x", "Script", Map.of(), List.of())));
        var r = validator.validate(s);
        assertFalse(r.ok());
        assertTrue(r.message().contains("unknown type"), r.message());
    }

    @Test
    void rejectsMissingProp() {
        Surface s = new Surface("1.0", "s1", "t", map(
                new Component("t", "Text", Map.of(), List.of())));
        var r = validator.validate(s);
        assertFalse(r.ok());
        assertTrue(r.message().contains("required"), r.message());
    }

    @Test
    void rejectsWrongPropType() {
        Surface s = new Surface("1.0", "s1", "sl", map(
                new Component("sl", "Slider", Map.of("name", "x", "min", "zero", "max", 10), List.of())));
        assertFalse(validator.validate(s).ok());
    }

    @Test
    void rejectsDanglingChild() {
        Surface s = new Surface("1.0", "s1", "card", map(
                new Component("card", "Card", Map.of(), List.of("nope"))));
        var r = validator.validate(s);
        assertFalse(r.ok());
        assertTrue(r.message().contains("missing child"), r.message());
    }

    @Test
    void rejectsUnreachableComponent() {
        Surface s = new Surface("1.0", "s1", "t", map(
                new Component("t", "Text", Map.of("value", "hi"), List.of()),
                new Component("ghost", "Text", Map.of("value", "boo"), List.of())));
        var r = validator.validate(s);
        assertFalse(r.ok());
        assertTrue(r.message().contains("unreachable"), r.message());
    }

    @Test
    void rejectsCycle() {
        Surface s = new Surface("1.0", "s1", "a", map(
                new Component("a", "Card", Map.of(), List.of("b")),
                new Component("b", "Card", Map.of(), List.of("a"))));
        var r = validator.validate(s);
        assertFalse(r.ok());
        assertTrue(r.message().contains("cycle"), r.message());
    }

    @Test
    void rejectsChildrenOnLeaf() {
        Surface s = new Surface("1.0", "s1", "t", map(
                new Component("t", "Text", Map.of("value", "hi"), List.of("u")),
                new Component("u", "Text", Map.of("value", "hi2"), List.of())));
        var r = validator.validate(s);
        assertFalse(r.ok());
        assertTrue(r.message().contains("does not accept children"), r.message());
    }

    @Test
    void patchAppliesAndStaysImmutable() {
        Surface s = new Surface("1.0", "s1", "stack", map(
                new Component("stack", "Stack", Map.of("gap", "md"), List.of("t1")),
                new Component("t1", "Text", Map.of("value", "before"), List.of())));

        Surface patched = s.apply(new Patch("s1", List.of(
                new Op("set_props", "t1", null, Map.of("value", "after"), null),
                new Op("add", "t2", "Badge", Map.of("value", "live"), null),
                new Op("set_children", "stack", null, null, List.of("t1", "t2")))));

        assertEquals("before", s.components().get("t1").props().get("value"));
        assertEquals("after", patched.components().get("t1").props().get("value"));
        assertEquals(List.of("t1", "t2"), patched.components().get("stack").children());
        assertTrue(validator.validate(patched).ok(), validator.validate(patched).message());
    }

    @Test
    void patchRejectsUnknownId() {
        Surface s = Surface.empty("s1");
        assertThrows(IllegalArgumentException.class,
                () -> s.apply(new Patch("s1", List.of(
                        new Op("set_props", "nope", null, Map.of("value", 1), null)))));
    }

    @Test
    void registryDescribesEveryType() {
        assertTrue(registry.ids().size() >= 25, "expected a real library, got " + registry.ids().size());
        assertTrue(registry.catalog().contains("Slider"));
        assertTrue(registry.describe().get("components") instanceof List<?>);
    }
}
