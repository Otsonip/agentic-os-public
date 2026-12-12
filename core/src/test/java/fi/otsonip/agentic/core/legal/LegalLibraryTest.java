package fi.otsonip.agentic.core.legal;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The corpus is the part of this feature that can be wrong in the most embarrassing way, so it is
 * tested first: every section must load, carry a locator, point at Finlex, and be long enough to be
 * a paragraph rather than a heading that lost its body during the harvest.
 */
class LegalLibraryTest {

    private final LegalLibrary library = LegalLibrary.bundled();

    @Test
    void theCorpusShipsSeventeenSectionsOfThreeActs() {
        assertEquals(17, library.size());
        assertEquals(3, library.all().stream().map(Statute::act).distinct().count());
        assertTrue(library.all().stream().allMatch(s -> s.act().equals("417/2007")
                || s.act().equals("361/1983") || s.act().equals("704/1975")));
    }

    @Test
    void everySectionHasAnAddressAndRealText() {
        for (Statute s : library.all()) {
            assertTrue(s.url().startsWith("https://www.finlex.fi/"), s.id() + " has no Finlex address");
            assertTrue(s.text().length() > 60, s.id() + " text is suspiciously short");
            assertTrue(s.text().contains(" "), s.id() + " text is one word");
            assertFalse(s.locator().isBlank(), s.id() + " has no locator");
        }
    }

    @Test
    void theTextIsTheActsTextNotAParaphrase() {
        Statute custody = library.all().stream()
                .filter(s -> s.id().equals("361/1983:1")).findFirst().orElseThrow();
        assertTrue(custody.text().startsWith("Lapsen huollon tarkoituksena on turvata lapsen "
                + "tasapainoinen kehitys ja hyvinvointi"), custody.text());

        Statute support = library.all().stream()
                .filter(s -> s.id().equals("704/1975:1")).findFirst().orElseThrow();
        assertTrue(support.text().startsWith("Lapsella on oikeus riittävään elatukseen."), support.text());
    }

    @Test
    void searchIsStableAndRanked() {
        List<LegalLibrary.Hit> first = library.search("tapaamisoikeus", 10);
        List<LegalLibrary.Hit> second = library.search("tapaamisoikeus", 10);

        assertFalse(first.isEmpty());
        assertEquals(first, second, "the same query must not reorder");
        assertTrue(first.get(0).statute().id().equals("361/1983:2"),
                "the section about tapaamisoikeus must lead: " + first.get(0).statute().id());
        assertTrue(first.get(0).score() >= first.get(first.size() - 1).score());
    }

    @Test
    void aQueryWithNoTermsReturnsNothing() {
        assertTrue(library.search("", 10).isEmpty());
        assertTrue(library.search("ja", 10).isEmpty());
    }

    @Test
    void aBroaderQueryReachesSeveralActs() {
        var hits = library.search("lapsi", 40);
        assertTrue(hits.size() > 10, "17 sections mention lapsi; got " + hits.size());
        assertTrue(LegalForm.acts(hits) >= 3, "hits should span all three acts");
    }
}
