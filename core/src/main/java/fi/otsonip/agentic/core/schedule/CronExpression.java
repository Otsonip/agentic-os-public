package fi.otsonip.agentic.core.schedule;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.BitSet;

/**
 * AT1: just enough cron to schedule a job, and no more.
 *
 * <p>Five fields (minute, hour, day-of-month, month, day-of-week), each a list of numbers, ranges
 * {@code a-b}, steps {@code *&#47;n} or {@code a-b/n}, and {@code *}. Day-of-week is 0–6 with Sunday as
 * 0, and both day fields are OR-ed when both are restricted — the traditional (and surprising) cron
 * rule, kept because the alternative silently changes what an existing expression means.
 *
 * <p>Deliberately absent: named months and weekdays, {@code @daily} macros, seconds. A scheduler
 * that accepts more syntax than the product uses is a scheduler whose behaviour nobody can predict
 * from the jobs file alone.
 */
public final class CronExpression {

    private final BitSet minutes = new BitSet(60);
    private final BitSet hours = new BitSet(24);
    private final BitSet days = new BitSet(32);       // 1..31
    private final BitSet months = new BitSet(13);     // 1..12
    private final BitSet weekdays = new BitSet(7);    // 0..6
    private boolean dayRestricted;
    private boolean weekdayRestricted;
    private final String text;

    private CronExpression(String text) {
        this.text = text;
    }

    public static CronExpression parse(String expression) {
        if (expression == null || expression.isBlank()) {
            throw new IllegalArgumentException("cron expression is empty");
        }
        String[] parts = expression.trim().split("\\s+");
        if (parts.length != 5) {
            throw new IllegalArgumentException("cron needs five fields, got " + parts.length + ": " + expression);
        }
        CronExpression cron = new CronExpression(expression.trim());
        cron.fill(cron.minutes, parts[0], 0, 59, "minute");
        cron.fill(cron.hours, parts[1], 0, 23, "hour");
        cron.fill(cron.days, parts[2], 1, 31, "day-of-month");
        cron.fill(cron.months, parts[3], 1, 12, "month");
        cron.fill(cron.weekdays, parts[4], 0, 6, "day-of-week");
        cron.dayRestricted = !"*".equals(parts[2]);
        cron.weekdayRestricted = !"*".equals(parts[4]);
        return cron;
    }

    private void fill(BitSet target, String field, int min, int max, String label) {
        for (String piece : field.split(",")) {
            if (piece.isBlank()) {
                throw new IllegalArgumentException("empty " + label + " field in " + text);
            }
            int step = 1;
            String body = piece;
            int slash = piece.indexOf('/');
            if (slash >= 0) {
                body = piece.substring(0, slash);
                step = Integer.parseInt(piece.substring(slash + 1));
                if (step <= 0) {
                    throw new IllegalArgumentException("step must be positive in " + label + ": " + piece);
                }
            }
            int from;
            int to;
            if ("*".equals(body)) {
                from = min;
                to = max;
            } else if (body.contains("-")) {
                String[] range = body.split("-", 2);
                from = Integer.parseInt(range[0].trim());
                to = Integer.parseInt(range[1].trim());
            } else {
                from = Integer.parseInt(body.trim());
                to = from;
            }
            if (from < min || to > max || from > to) {
                throw new IllegalArgumentException(label + " out of range: " + piece + " (allowed " + min + "–" + max + ")");
            }
            for (int v = from; v <= to; v += step) {
                target.set(v);
            }
        }
    }

    /** The first slot strictly after {@code after}, or empty when a year of searching finds none. */
    public java.util.Optional<Instant> nextAfter(Instant after, ZoneId zone) {
        ZonedDateTime t = ZonedDateTime.ofInstant(after, zone).withSecond(0).withNano(0).plusMinutes(1);
        ZonedDateTime limit = t.plusYears(1);
        while (t.isBefore(limit)) {
            if (!matches(t)) {
                // Skip whole hours and days rather than minute by minute where it is safe.
                if (!months.get(t.getMonthValue())) {
                    t = t.plusMonths(1).withDayOfMonth(1).withHour(0).withMinute(0);
                } else if (!days.get(t.getDayOfMonth()) && !weekdays.get(t.getDayOfWeek().getValue() % 7)) {
                    t = t.plusDays(1).withHour(0).withMinute(0);
                } else if (!hours.get(t.getHour())) {
                    t = t.plusHours(1).withMinute(0);
                } else {
                    t = t.plusMinutes(1);
                }
                continue;
            }
            return java.util.Optional.of(t.toInstant());
        }
        return java.util.Optional.empty();
    }

    /** True when the given local time matches every field; the OR rule applies to day fields. */
    public boolean matches(ZonedDateTime t) {
        if (!minutes.get(t.getMinute()) || !hours.get(t.getHour()) || !months.get(t.getMonthValue())) {
            return false;
        }
        boolean dayOk = days.get(t.getDayOfMonth());
        boolean weekdayOk = weekdays.get(t.getDayOfWeek().getValue() % 7);
        if (dayRestricted && weekdayRestricted) {
            return dayOk || weekdayOk;
        }
        if (dayRestricted) {
            return dayOk;
        }
        if (weekdayRestricted) {
            return weekdayOk;
        }
        return true;
    }

    public String text() {
        return text;
    }

    @Override
    public String toString() {
        return text;
    }
}
