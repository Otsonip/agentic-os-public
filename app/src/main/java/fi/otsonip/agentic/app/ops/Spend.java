package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What the model calls have cost, in cents, from the tokens the ledger already records.
 *
 * <p>A price is a fact about a vendor's list, not about this program: the table is empty by default and an
 * installation fills it in. With no prices the answer is {@link Result#measured()} == false rather than zero —
 * "no price configured" and "cost nothing" are different claims, and only one of them is true.
 *
 * <p>Why this exists: the spend cell of the adversary matrix asks how much can be spent before something says no.
 * A budget in calls and writes answers part of it; money needs a price and a sum.
 */
public final class Spend {

    private Spend() {
    }

    /** Cents per million tokens, prompt and completion, for one model. */
    public record Price(double promptCentsPerMTok, double completionCentsPerMTok) {
        public Price {
            if (promptCentsPerMTok < 0 || completionCentsPerMTok < 0) {
                throw new IllegalArgumentException("a price cannot be negative");
            }
        }
    }

    /** One model's line: tokens and the money they cost. */
    public record Line(String model, long promptTokens, long completionTokens, double cents) {
    }

    /** The total, and whether any price was known at all. */
    public record Result(double cents, boolean measured, java.util.List<Line> lines) {
        public String describe() {
            if (!measured) {
                return "spend: no prices configured, so this is not measured";
            }
            return String.format(java.util.Locale.ROOT, "spend: %.2f cents over %d model(s)", cents, lines.size());
        }
    }

    /**
     * Sums the {@code llm} rows against the price table. A model without a price contributes its tokens to the
     * line but zero to the total, and the result says it was only partly measured — silently treating an unknown
     * price as free is how a budget report becomes a lie.
     */
    public static Result of(Db db, Map<String, Price> prices) {
        Map<String, long[]> tokens = new LinkedHashMap<>();
        try (var rs = db.query("SELECT subject, units FROM events WHERE kind='llm'")) {
            while (rs.next()) {
                String model = rs.getString(1);
                String units = rs.getString(2);
                long[] t = tokens.computeIfAbsent(model == null ? "unknown" : model, k -> new long[2]);
                t[0] += parse(units, "promptTokens=");
                t[1] += parse(units, "completionTokens=");
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }

        java.util.List<Line> lines = new java.util.ArrayList<>();
        double total = 0;
        boolean measured = false;
        for (Map.Entry<String, long[]> e : tokens.entrySet()) {
            Price price = prices == null ? null : prices.get(e.getKey());
            double cents = price == null ? 0
                    : (e.getValue()[0] / 1_000_000.0) * price.promptCentsPerMTok()
                    + (e.getValue()[1] / 1_000_000.0) * price.completionCentsPerMTok();
            if (price != null) {
                measured = true;
            }
            total += cents;
            lines.add(new Line(e.getKey(), e.getValue()[0], e.getValue()[1], cents));
        }
        lines.sort(java.util.Comparator.comparingDouble(Line::cents).reversed().thenComparing(Line::model));
        return new Result(total, measured, java.util.List.copyOf(lines));
    }

    private static long parse(String units, String key) {
        if (units == null) {
            return 0;
        }
        for (String part : units.split(" ")) {
            if (part.startsWith(key)) {
                try {
                    return Long.parseLong(part.substring(key.length()));
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
        }
        return 0;
    }
}
