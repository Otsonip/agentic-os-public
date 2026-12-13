package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;

import java.util.Map;

/**
 * The spend gate: the one place that answers "may this call happen at all".
 *
 * <p>{@link Spend} says what was spent; this says whether the next call is allowed, and it is asked at the call
 * site rather than in a report. The rule has three cases, and the third is the one that keeps it honest:
 *
 * <ul>
 *   <li>no budget configured ({@code cents <= 0}) — allowed, because most installations have no price list;</li>
 *   <li>a budget but no prices ({@code measured == false}) — allowed, and the reason says the limit is unmeasured.
 *       Refusing on an unmeasured number would be a limit nobody can explain;</li>
 *   <li>measured and over — refused, with the sum and the limit in the reason.</li>
 * </ul>
 *
 * <p>Installed once by the configuration, like the audit log's ledger: the router asks a static question because it
 * is constructed deep inside the Spring graph and a null check there would be a branch nobody tests.
 */
public final class SpendBudget {

    private static volatile Gate gate = new Gate(null, 0, Map.of());

    private SpendBudget() {
    }

    public record Gate(Db db, double budgetCents, Map<String, Spend.Price> prices) {
    }

    public static void install(Db db, double budgetCents, Map<String, Spend.Price> prices) {
        gate = new Gate(db, budgetCents, prices == null ? Map.of() : Map.copyOf(prices));
    }

    /** Tests only: back to "no budget", so one test cannot leak a limit into another. */
    static void reset() {
        gate = new Gate(null, 0, Map.of());
    }

    /** @return null when the call may proceed, or the sentence the caller shows and the ledger records. */
    public static String refusal() {
        Gate g = gate;
        if (g.db() == null || g.budgetCents() <= 0) {
            return null;
        }
        Spend.Result spent = Spend.of(g.db(), g.prices());
        if (!spent.measured()) {
            return null;
        }
        Verdict verdict = decide(spent.cents(), g.budgetCents());
        // An allow is silence: an empty string is truthy to `if (x != null)` and would stop every call.
        return verdict.allow() ? null : verdict.reason();
    }

    /** The rule, without a database: this is what the tests hold. */
    public record Verdict(boolean allow, String reason) {
    }

    public static Verdict decide(double spentCents, double budgetCents) {
        if (budgetCents <= 0) {
            return new Verdict(true, "");
        }
        if (spentCents < budgetCents) {
            return new Verdict(true, "");
        }
        return new Verdict(false, "budget: the spend is " + String.format(java.util.Locale.ROOT, "%.2f", spentCents)
                + " cents and the limit is " + String.format(java.util.Locale.ROOT, "%.2f", budgetCents)
                + " cents; raise agentic.budget.cents or lower the model");
    }
}
