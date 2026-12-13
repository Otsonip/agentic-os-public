package fi.otsonip.agentic.app.render;

import fi.otsonip.agentic.core.protocol.UiProtocol;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The judge exists so "looks fine" becomes a number. Each test is a surface a person would have caught by
 * eye — and a model cannot, because it never sees the screen.
 */
class UiJudgeTest {

    private static UiProtocol.Surface surface(String root, Map<String, UiProtocol.Component> components) {
        return new UiProtocol.Surface("1.0", "s", root, components);
    }

    private static UiProtocol.Component c(String id, String type, List<String> children) {
        return new UiProtocol.Component(id, type, Map.of(), children);
    }

    private static UiProtocol.Component text(String id, String value) {
        return new UiProtocol.Component(id, "Text", Map.of("value", value), List.of());
    }

    private final UiJudge judge = new UiJudge();

    @Test
    void aCleanTreeSaysSoWithItsShape() {
        Map<String, UiProtocol.Component> c = new LinkedHashMap<>();
        c.put("r", c("r", "Stack", List.of("a", "b")));
        c.put("a", text("a", "The first"));
        c.put("b", text("b", "Toinen"));

        var v = judge.judge(surface("r", c), 1200);

        assertTrue(v.clean(), v.findings().toString());
        assertEquals(3, v.components());
        assertEquals(2, v.depth());
        assertTrue(UiJudge.summary(v).startsWith("clean: 3 components"));
    }

    @Test
    void aComponentNobodyPointsAtIsNamed() {
        Map<String, UiProtocol.Component> c = new LinkedHashMap<>();
        c.put("r", c("r", "Stack", List.of("a")));
        c.put("a", text("a", "visible"));
        c.put("lost", text("lost", "never visible"));

        var v = judge.judge(surface("r", c), 1200);

        assertEquals("orphan", v.findings().get(0).kind());
        assertEquals("lost", v.findings().get(0).id());
        assertTrue(v.findings().get(0).text().contains("never draw"));
    }

    @Test
    void aChildThatDoesNotExistIsADanglingReference() {
        Map<String, UiProtocol.Component> c = new LinkedHashMap<>();
        c.put("r", c("r", "Stack", List.of("ghost")));

        var v = judge.judge(surface("r", c), 1200);

        assertEquals("dangling-child", v.findings().get(0).kind());
    }

    @Test
    void aDeepChainIsMeasuredAgainstTheLimit() {
        Map<String, UiProtocol.Component> c = new LinkedHashMap<>();
        c.put("r", c("r", "Stack", List.of("1")));
        c.put("1", c("1", "Stack", List.of("2")));
        c.put("2", c("2", "Stack", List.of("3")));
        c.put("3", c("3", "Stack", List.of("4")));
        c.put("4", c("4", "Stack", List.of("5")));
        c.put("5", c("5", "Stack", List.of("6")));
        c.put("6", c("6", "Stack", List.of("7")));
        c.put("7", text("7", "syvin"));

        var v = judge.judge(surface("r", c), 1200);

        var depth = v.findings().stream().filter(f -> f.kind().equals("depth")).findFirst().orElseThrow();
        assertEquals(7, depth.measured().intValue());
        assertEquals(UiJudge.MAX_DEPTH, depth.want().intValue());
    }

    @Test
    void theSameBlockRepeatedIsProbablyAMistake() {
        Map<String, UiProtocol.Component> c = new LinkedHashMap<>();
        c.put("r", c("r", "Stack", List.of("a", "b")));
        c.put("a", text("a", "Sama lause"));
        c.put("b", text("b", "Sama lause"));

        var v = judge.judge(surface("r", c), 1200);

        var rep = v.findings().stream().filter(f -> f.kind().equals("repeated-block")).findFirst().orElseThrow();
        assertEquals(2, rep.measured().intValue());
        assertTrue(rep.text().contains("a, b"));
    }

    @Test
    void anEmptySurfaceIsAVerdictNotACrash() {
        var v = judge.judge(UiProtocol.Surface.empty("s"), 1200);
        assertFalse(v.clean());
        assertEquals("empty-surface", v.findings().get(0).kind());
        assertEquals(0, v.components());
    }
}
