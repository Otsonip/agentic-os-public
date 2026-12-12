package fi.otsonip.agentic.app.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * H2: the chat renders the two shapes a model reaches for most and the old renderer dropped —
 * numbered steps and small tables. Each test asserts the tag <em>and</em> that nothing unescaped
 * came through, because a Markdown renderer's failure mode is not a missing tag, it is a tag.
 */
class MdTest {

    @Test
    void orderedListBecomesOl() {
        String html = Md.toHtml("1. hae lupa\n2. kirjoita\n3. tarkista");
        assertTrue(html.contains("<ol><li>hae lupa</li><li>kirjoita</li><li>tarkista</li></ol>"), html);
    }

    @Test
    void orderedListStartingElsewhereKeepsItsNumber() {
        String html = Md.toHtml("3. third\n4. fourth");
        assertTrue(html.contains("<ol start=\"3\">"), html);
        assertTrue(html.contains("<li>third</li>"), html);
    }

    @Test
    void listClosesWhenTheTableStarts() {
        String html = Md.toHtml("1. eka\n| a | b |\n|---|---|\n| 1 | 2 |");
        assertTrue(html.indexOf("</ol>") < html.indexOf("<table"), html);
    }

    @Test
    void tableRendersHeadAndBody() {
        String html = Md.toHtml("| Nimi | Kesto |\n|---|---|\n| haku | 2 pv |\n| koonti | 1 pv |");
        assertTrue(html.contains("<table class=\"table\"><thead><tr><th>Nimi</th><th>Kesto</th></tr></thead>"), html);
        assertTrue(html.contains("<tbody><tr><td>haku</td><td>2 pv</td></tr><tr><td>koonti</td><td>1 pv</td></tr></tbody></table>"), html);
    }

    @Test
    void rightAlignedColumnGetsTheNumericClass() {
        String html = Md.toHtml("| Nimi | pv |\n|---|--:|\n| haku | 2 |");
        assertTrue(html.contains("<th class=\"num\">pv</th>"), html);
        assertTrue(html.contains("<td class=\"num\">2</td>"), html);
    }

    @Test
    void tableCellsAreEscapedAndShortRowsArePadded() {
        String html = Md.toHtml("| a | b |\n|---|---|\n| <script>alert(1)</script> |");
        assertFalse(html.contains("<script>"), html);
        assertTrue(html.contains("&lt;script&gt;"), html);
        assertTrue(html.contains("<td></td>"), "a missing cell renders empty, not merged: " + html);
    }

    @Test
    void escapedPipeStaysInsideTheCell() {
        String html = Md.toHtml("| field | value |\n|---|---|\n| mode | 2d \\| 3d |");
        assertTrue(html.contains("<td>2d | 3d</td>"), html);
    }

    @Test
    void headerWithoutSeparatorIsAParagraph() {
        String html = Md.toHtml("| not | a table |\n| but | text |");
        assertFalse(html.contains("<table"), html);
        assertTrue(html.startsWith("<p>"), html);
    }

    @Test
    void fencedCodeIsUntouchedByTableAndListRules() {
        String html = Md.toHtml("```\n1. not a list\n| a | b |\n|---|---|\n```");
        assertTrue(html.contains("<pre class=\"code\"><code>"), html);
        assertFalse(html.contains("<ol>"), html);
        assertFalse(html.contains("<table"), html);
        assertTrue(html.contains("1. not a list"), html);
    }

    @Test
    void plainParagraphSurvives() {
        assertEquals("<p>Hei <strong>maailma</strong>.</p>", Md.toHtml("Hei **maailma**."));
    }
}
