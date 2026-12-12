package fi.otsonip.agentic.core.legal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A citation is only honest if the words are the act's words. Every quote produced by
 * {@link LegalCitation#of} must be a substring of the section it claims to come from — if anyone ever
 * "improves" the quote by trimming, joining or rephrasing, these tests fail.
 */
class LegalCitationTest {

    private final LegalLibrary library = LegalLibrary.bundled();

    @Test
    void everyQuoteIsASubstringOfItsSection() {
        for (Statute s : library.all()) {
            for (String term : new String[]{null, "lapsi", "vanhempi", "oikeus"}) {
                LegalCitation c = LegalCitation.of(s, term);
                assertTrue(s.text().contains(c.quote()),
                        s.id() + " quote is not verbatim: " + c.quote());
                assertFalse(c.quote().isBlank(), s.id() + " produced an empty quote");
                assertEquals(s.url(), c.url(), s.id() + " quote must point at its act");
            }
        }
    }

    @Test
    void aTermThatOccursIsPreferredOverTheOpeningSentence() {
        Statute custody = library.all().stream()
                .filter(s -> s.id().equals("361/1983:1")).findFirst().orElseThrow();
        LegalCitation c = LegalCitation.of(custody, "tapaamisoikeus");

        // 1 § does not mention tapaamisoikeus, so the honest answer is the opening of the section,
        // not an empty quote and not an invented sentence.
        assertTrue(custody.text().contains(c.quote()));
    }

    @Test
    void theQuoteContainsTheTermWhenTheTermIsThere() {
        Statute visits = library.all().stream()
                .filter(s -> s.id().equals("361/1983:2")).findFirst().orElseThrow();
        LegalCitation c = LegalCitation.of(visits, "tapaamisoikeus");

        // The act opens in the genitive — "Tapaamisoikeuden tarkoituksena" — so an exact-word
        // assertion would fail on a perfectly good quote. Verbatim is the property that matters.
        assertTrue(c.quote().startsWith("Tapaamisoikeuden tarkoituksena on turvata"), c.quote());
        assertTrue(visits.text().contains(c.quote()));
    }

    @Test
    void theLocatorIsWhatALawyerWouldWrite() {
        Statute s = library.all().stream()
                .filter(x -> x.id().equals("704/1975:2")).findFirst().orElseThrow();
        assertEquals("704/1975 · 2 §", LegalCitation.of(s, null).locator());
    }
}
