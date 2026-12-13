package fi.otsonip.agentic.app.docs;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The brand's signature is path data, and the raise is in it.
 *
 * <p>Why a test and not a picture: the rule ("os sits 14 % higher, the dot rides with it") is the kind of
 * thing that survives in prose and dies in an export. Two earlier attempts to use the vector in the lockup
 * lost the raise when the plate was rescaled, and nothing caught it — a render is judged by eye, and an eye
 * that has seen both versions accepts the wrong one.
 */
class BrandVectorTest {

    private static final Path ROOT = Path.of("..").toAbsolutePath().normalize();
    private static final Path WORDMARK = ROOT.resolve("brand/mark/wordmark.svg");
    private static final Path LOCKUP = ROOT.resolve("brand/compose_lockup.py");
    private static final Path VECTOR = ROOT.resolve("brand/vector_mark.py");

    private static String read(Path p) throws IOException {
        return Files.readString(p);
    }

    @Test
    void theWordmarkIsOutlinesAndNotText() throws IOException {
        String svg = read(WORDMARK);
        assertFalse(svg.contains("<text"), "a <text> element would need the font that produced it");
        long paths = Pattern.compile("<path").matcher(svg).results().count();
        assertTrue(paths >= 8, "one path per glyph and the dot; found " + paths);
        assertTrue(svg.contains("viewBox="), "without a viewBox a renderer cannot scale it");
    }

    @Test
    void theRaisedOsIsInThePathData() throws IOException {
        String svg = read(WORDMARK);
        Matcher m = Pattern.compile("translate\\(([-0-9.]+) ([-0-9.]+)\\)").matcher(svg);
        List<Double> shifts = m.results().map(r -> Double.parseDouble(r.group(2))).toList();
        assertTrue(shifts.size() >= 8, "every glyph carries its own translate; found " + shifts.size());
        long raised = shifts.stream().filter(y -> y < -1).count();
        assertEquals(2, raised, "the \"o\" and the \"s\" are the raised pair; the rest sit on the baseline");
        double raise = shifts.stream().filter(y -> y < -1).mapToDouble(Math::abs).max().orElse(0);
        assertTrue(raise >= 10, "a raise under 10 units at this viewBox is invisible: " + raise);
    }

    @Test
    void theLockupDrawsTheVectorAndNotTheFont() throws IOException {
        String lockup = read(LOCKUP);
        assertTrue(lockup.contains("import vector_mark"), "the lockup has to call the vector renderer");
        assertTrue(lockup.contains("vector_mark.scaled"), "and scale it to the size it needs");
        assertFalse(Pattern.compile("dr\\.text\\(\\(x, baseline\\), ch").matcher(lockup).find(),
                "the wordmark's letters must not be typeset any more");

        String vector = read(VECTOR);
        assertTrue(vector.contains("--default-background-color=00000000"),
                "a transparent plate is what keeps the mark usable on a dark surface");
        assertTrue(vector.contains("getbbox()"), "and the crop comes from the ink, not from the window");
    }
}
