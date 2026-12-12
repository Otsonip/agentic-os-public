package fi.otsonip.agentic.app.render;

import fi.otsonip.agentic.core.protocol.UiProtocol;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * "A picture is not finished because it was drawn."
 *
 * <p>The model cannot see the screen. Until now the only judge of a surface was a person looking at a
 * screenshot, which is unrepeatable, unmeasurable and absent at 3 a.m. This class reads the surface as a
 * tree and answers with numbers in the same shape a reviewer would write: <i>what</i>, <i>how much</i>,
 * <i>what is wanted</i>.
 *
 * <p>It is deliberately the tree-level half. Collisions and margins need laid-out boxes, and that is what
 * {@code tools/layout-check.mjs} measures in a real browser. Splitting the two keeps this hermetic — no
 * network, no Chrome, no flakiness — and lets the rendered half stay an explicit, slower check.
 */
public final class UiJudge {

    /** One finding: a number to change, not a hunt. */
    public record Finding(String id, String kind, Number measured, Number want, String text) {
    }

    public record Verdict(List<Finding> findings, int components, int depth, int textChars) {
        public boolean clean() {
            return findings.isEmpty();
        }
    }

    /** Depth beyond which a reader loses the thread, not a technical limit. */
    static final int MAX_DEPTH = 6;
    /** Children beyond which a container stops being scannable. */
    static final int MAX_CHILDREN = 12;
    /** A single text block longer than this belongs in a document, not a card. */
    static final int MAX_TEXT = 1200;

    public Verdict judge(UiProtocol.Surface surface, int minTextGap) {
        List<Finding> findings = new ArrayList<>();
        if (surface == null || surface.components().isEmpty()) {
            findings.add(new Finding("-", "empty-surface", 0, 1,
                    "the surface has no components — nothing will be drawn"));
            return new Verdict(findings, 0, 0, 0);
        }
        String root = surface.root();
        if (root == null || !surface.components().containsKey(root)) {
            findings.add(new Finding(String.valueOf(root), "missing-root", 0, 1,
                    "root \"" + root + "\" is not among the components"));
        }

        // Reachability: a component nobody points at is silent work that never appears.
        Set<String> reachable = new HashSet<>();
        int depth = 0;
        if (root != null && surface.components().containsKey(root)) {
            depth = walk(root, surface.components(), reachable, 1, findings);
        }
        for (String id : surface.components().keySet()) {
            if (!reachable.contains(id)) {
                findings.add(new Finding(id, "orphan", 0, 1,
                        "component \"" + id + "\" is not reachable from the root, so it will never draw"));
            }
        }

        int textChars = 0;
        Map<String, List<String>> seenText = new LinkedHashMap<>();
        for (UiProtocol.Component c : surface.components().values()) {
            Object value = c.props() == null ? null : c.props().get("value");
            if (value instanceof String text) {
                textChars += text.length();
                if (text.length() > MAX_TEXT) {
                    findings.add(new Finding(c.id(), "text-length", text.length(), MAX_TEXT,
                            c.id() + " holds " + text.length() + " characters; a block over " + MAX_TEXT
                                    + " reads as a wall"));
                }
                String key = c.type() + "|" + text.strip();
                seenText.computeIfAbsent(key, k -> new ArrayList<>()).add(c.id());
            }
        }
        for (List<String> ids : seenText.values()) {
            if (ids.size() > 1) {
                // Sorted, because Surface copies its map and the iteration order is not the author's.
                List<String> sorted = ids.stream().sorted().toList();
                findings.add(new Finding(sorted.get(sorted.size() - 1), "repeated-block", sorted.size(), 1,
                        "the same " + sorted.size() + " blocks repeat identically ("
                                + String.join(", ", sorted) + "); one of them is probably not meant to be there"));
            }
        }
        return new Verdict(findings, surface.components().size(), depth, textChars);
    }

    /** Depth-first walk that also stocks the findings only a parent can see. */
    private int walk(String id, Map<String, UiProtocol.Component> all, Set<String> seen, int level,
                     List<Finding> findings) {
        if (!seen.add(id)) {
            findings.add(new Finding(id, "cycle", level, 1,
                    "\"" + id + "\" is its own ancestor; the tree would draw forever"));
            return level;
        }
        UiProtocol.Component c = all.get(id);
        if (c == null) {
            findings.add(new Finding(id, "dangling-child", 0, 1,
                    "\"" + id + "\" is referenced as a child but does not exist"));
            return level;
        }
        int deepest = level;
        if (level > MAX_DEPTH) {
            findings.add(new Finding(id, "depth", level, MAX_DEPTH,
                    "\"" + id + "\" sits " + level + " levels deep; the reader has to hold too many frames"));
        }
        if (c.children().size() > MAX_CHILDREN) {
            findings.add(new Finding(id, "fan-out", c.children().size(), MAX_CHILDREN,
                    "\"" + id + "\" has " + c.children().size() + " children; past " + MAX_CHILDREN
                            + " a container stops being scannable"));
        }
        for (String child : c.children()) {
            deepest = Math.max(deepest, walk(child, all, seen, level + 1, findings));
        }
        return deepest;
    }

    /** A one-line answer for the model, so a clean report is still visible as an event. */
    public static String summary(Verdict v) {
        if (v.clean()) {
            return "clean: " + v.components() + " components, depth " + v.depth() + ", " + v.textChars()
                    + " characters of text";
        }
        Set<String> kinds = new LinkedHashSet<>();
        v.findings().forEach(f -> kinds.add(f.kind()));
        return v.findings().size() + " finding(s) [" + String.join(", ", kinds) + "] in " + v.components()
                + " components";
    }
}
