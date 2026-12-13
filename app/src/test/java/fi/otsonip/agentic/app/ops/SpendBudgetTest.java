package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The gate has three cases and the third is the one that keeps it honest: an unmeasured spend must not refuse,
 * because a limit nobody can explain gets switched off the first time it fires.
 */
class SpendBudgetTest {

    private static final Spend.Price PRICE = new Spend.Price(100, 400);

    @AfterEach
    void tearDown() {
        SpendBudget.reset();
    }

    private static void spend(Db db, long promptTokens) {
        db.event("llm", "coder", "a", "ok", 5, Map.of(),
                Map.of("promptTokens", promptTokens, "completionTokens", 0), "");
    }

    @Test
    void noBudgetMeansNoRefusal() {
        assertEquals(new SpendBudget.Verdict(true, ""), SpendBudget.decide(999, 0));
        assertNull(SpendBudget.refusal(), "nothing installed, nothing refused");
    }

    @Test
    void underTheLimitIsAllowedAndOverIsRefusedWithBothNumbers() {
        assertTrue(SpendBudget.decide(99, 100).allow());
        var over = SpendBudget.decide(100, 100);

        assertFalse(over.allow());
        assertTrue(over.reason().contains("100.00"), over.reason());
        assertTrue(over.reason().contains("agentic.budget.cents"), "and it says how to change the limit");
    }

    @Test
    void anUnmeasuredSpendDoesNotRefuse() {
        try (Db db = Db.inMemory()) {
            spend(db, 10_000_000);
            SpendBudget.install(db, 1, Map.of()); // a budget, but no prices for this model

            assertNull(SpendBudget.refusal(), "an unmeasured number cannot justify a refusal");
        }
    }

    @Test
    void aMeasuredSpendOverTheLimitIsRefusedAtTheGate() {
        try (Db db = Db.inMemory()) {
            spend(db, 1_000_000); // 100 cents at this price
            SpendBudget.install(db, 50, Map.of("a", PRICE));

            String refusal = SpendBudget.refusal();

            assertNotNull(refusal);
            assertTrue(refusal.startsWith("budget:"), refusal);
            assertTrue(refusal.contains("100.00"), refusal);
        }
    }

    @Test
    void theGateStaysOpenUntilTheLimitIsReached() {
        try (Db db = Db.inMemory()) {
            spend(db, 100_000); // 10 cents
            SpendBudget.install(db, 50, Map.of("a", PRICE));
            assertNull(SpendBudget.refusal());

            spend(db, 500_000); // +50 = 60 cents
            assertNotNull(SpendBudget.refusal());
        }
    }
}
