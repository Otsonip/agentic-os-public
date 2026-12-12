package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Money is the one budget a log can lie about most easily: tokens are recorded, prices are not, and a missing
 * price that is treated as zero turns "we did not measure" into "it was free".
 */
class SpendTest {

    private static final Spend.Price PRICE = new Spend.Price(100, 400); // 1 € / 4 € per million tokens

    private static void llm(Db db, String model, long prompt, long completion) {
        db.event("llm", "coder", model, "ok", 10, Map.of(),
                Map.of("promptTokens", prompt, "completionTokens", completion), "");
    }

    @Test
    void tokensArePricedPerMillionAndSummedPerModel() {
        try (Db db = Db.inMemory()) {
            llm(db, "a", 1_000_000, 0);
            llm(db, "a", 500_000, 250_000);

            Spend.Result result = Spend.of(db, Map.of("a", PRICE));

            assertTrue(result.measured());
            assertEquals(1, result.lines().size());
            // 1.5M prompt at 100 cents + 0.25M completion at 400 cents = 150 + 100 = 250 cents
            assertEquals(250.0, result.cents(), 0.01);
            assertEquals(1_500_000, result.lines().get(0).promptTokens());
            assertEquals(250_000, result.lines().get(0).completionTokens());
        }
    }

    @Test
    void anUnknownPriceIsNotFree() {
        try (Db db = Db.inMemory()) {
            llm(db, "mystery-model", 10_000_000, 0);

            Spend.Result result = Spend.of(db, Map.of("a", PRICE));

            assertFalse(result.measured(), "no price for this model means not measured, not zero");
            assertEquals(0.0, result.cents(), 0.01);
            assertTrue(result.describe().contains("not measured"), result.describe());
            assertEquals(1, result.lines().size(), "the tokens are still reported");
        }
    }

    @Test
    void onePricedModelAmongUnknownOnesIsAPartialAnswer() {
        try (Db db = Db.inMemory()) {
            llm(db, "a", 1_000_000, 0);
            llm(db, "b", 1_000_000, 0);

            Spend.Result result = Spend.of(db, Map.of("a", PRICE));

            assertTrue(result.measured(), "a is priced, so something was measured");
            assertEquals(100.0, result.cents(), 0.01);
            assertEquals(2, result.lines().size());
            assertEquals("a", result.lines().get(0).model(), "the expensive line first");
        }
    }

    @Test
    void noEventsIsZeroAndNotMeasured() {
        try (Db db = Db.inMemory()) {
            Spend.Result result = Spend.of(db, Map.of("a", PRICE));

            assertEquals(0.0, result.cents(), 0.01);
            assertFalse(result.measured());
            assertTrue(result.lines().isEmpty());
        }
    }
}
