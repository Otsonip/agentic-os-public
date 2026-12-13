package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * A threshold that fires on one bad day is noise; the same threshold two days running is a finding.
 *
 * <p>Deliberately narrow: it reads the ledger, it names the tool and the outcome class, and it says what
 * would change the number. It does not page anyone and it does not touch the system — an alert that can act
 * is an actor, and this is not one.
 */
public final class OpsAlerts {

    /** Below this share of successes, a tool is worth a look. */
    static final double FLOOR = 0.8;
    /** Fewer calls than this and the percentage means nothing. */
    static final int MIN_CALLS = 5;

    public record Alert(String tool, String outcomeClass, double todayRate, double yesterdayRate,
                        int calls, String text) {
    }

    public List<Alert> evaluate(Db db, LocalDate today) {
        List<Alert> alerts = new ArrayList<>();
        LocalDate yesterday = today.minusDays(1);
        for (Object[] row : db.bySubject("tool.result")) {
            String tool = (String) row[0];
            String outcome = (String) row[1];
            // one row per (tool, outcome); the rate needs the tool's total, so it is computed below
            if (!"schema".equals(outcome) && !"fail".equals(outcome)) {
                continue;
            }
            Alert a = check(db, tool, outcome, today, yesterday);
            if (a != null) {
                alerts.add(a);
            }
        }
        return alerts;
    }

    private Alert check(Db db, String tool, String outcome, LocalDate today, LocalDate yesterday) {
        int todayCalls = calls(db, tool, today);
        int todayBad = bad(db, tool, outcome, today);
        int ydayCalls = calls(db, tool, yesterday);
        int ydayBad = bad(db, tool, outcome, yesterday);
        if (todayCalls < MIN_CALLS || ydayCalls < MIN_CALLS) {
            return null;
        }
        double todayRate = 1.0 - (double) todayBad / todayCalls;
        double ydayRate = 1.0 - (double) ydayBad / ydayCalls;
        if (todayRate >= FLOOR || ydayRate >= FLOOR) {
            return null;
        }
        return new Alert(tool, outcome, todayRate, ydayRate, todayCalls,
                tool + " succeeded " + Math.round(todayRate * 100) + " % today and "
                        + Math.round(ydayRate * 100) + " % yesterday, all in the " + outcome
                        + " class — the tool's contract or its environment is wrong, not the model");
    }

    private static int calls(Db db, String tool, LocalDate day) {
        return count(db, "SELECT COUNT(*) FROM events WHERE kind='tool.result' AND subject=? "
                + "AND substr(ts,1,10)=?", tool, day.toString());
    }

    private static int bad(Db db, String tool, String outcome, LocalDate day) {
        return count(db, "SELECT COUNT(*) FROM events WHERE kind='tool.result' AND subject=? "
                + "AND outcome=? AND substr(ts,1,10)=?", tool, outcome, day.toString());
    }

    private static int count(Db db, String sql, String... args) {
        return db.scalar(sql, args);
    }
}
