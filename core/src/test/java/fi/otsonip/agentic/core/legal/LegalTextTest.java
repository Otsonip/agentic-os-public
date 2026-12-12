package fi.otsonip.agentic.core.legal;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The harvest keeps §7's sub-headings inline ({@code #### 7 a § …}). The renderer must not print the
 * marker, and the citation must never quote across one. Both are checked against the real corpus.
 */
class LegalTextTest {

    private final Statute sectionSeven = LegalLibrary.bundled().all().stream()
            .filter(s -> s.id().equals("361/1983:7")).findFirst().orElseThrow();

    @Test
    void aSubHeadingBecomesASubsectionBlockAndLosesItsMarker() {
        List<LegalText.Block> blocks = LegalText.blocks(sectionSeven.text());

        assertTrue(blocks.stream().anyMatch(LegalText.Block::subsection),
                "7 § carries 7 a § and 7 b § inline");
        for (LegalText.Block b : blocks) {
            assertFalse(b.text().startsWith("####"), "marker leaked into the block: " + b.text());
        }
        assertTrue(blocks.stream().anyMatch(b -> b.subsection() && b.text().startsWith("7 a §")),
                "the label the section is known by must survive");
    }

    @Test
    void theConcatenatedBlocksStillContainTheOriginalWords() {
        String joined = String.join(" ", LegalText.blocks(sectionSeven.text()).stream()
                .map(LegalText.Block::text).toList());

        // Nothing is dropped except the marker itself.
        assertTrue(joined.contains("7 a §"));
        assertTrue(joined.contains("Sopimus lapsen tapaamisoikeudesta"));
        assertTrue(joined.contains("Vuoroasumisen"));
    }

    @Test
    void aCitationNeverCrossesASubHeadingMarker() {
        for (Statute s : LegalLibrary.bundled().all()) {
            LegalCitation c = LegalCitation.of(s, "lapsi");
            assertFalse(c.quote().contains("#"), s.id() + " quote contains a harvest marker: " + c.quote());
            assertTrue(s.text().contains(c.quote()), s.id() + " quote is not verbatim");
        }
    }

    @Test
    void plainSectionsAreOneParagraph() {
        Statute plain = LegalLibrary.bundled().all().stream()
                .filter(s -> s.id().equals("704/1975:1")).findFirst().orElseThrow();
        List<LegalText.Block> blocks = LegalText.blocks(plain.text());

        assertTrue(blocks.size() == 1 && !blocks.get(0).subsection());
    }
}
