package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The report the ledger exists for: which tools work, which ones fail, and how they fail.
 *
 * <p>A success rate alone is a number without a cause. The outcome classes are the point: `schema` means
 * the tool's own contract is unclear, `policy` means a gate did its job, `fail` means something broke.
 * Same rate, three different repairs.
 */
public final class Efficiency {

    public record ToolRow(String tool, long total, long ok, long schema, long policy, long fail,
                          double successRate, double avgMs) {
    }

    /** A model is a resource like any other: how often it answered, how slowly, at what size. */
    public record ModelRow(String model, long calls, double avgMs, long avgPromptTokens) {
    }

    /**
     * Two counts, not one: a page that calls both "events" teaches the reader to distrust it.
     */
    /** How long a request waited before a person opened it: the gate, as a number. */
    public record WaitRow(String reportId, long waitedMs, String kind) {
    }

    /** The wait a person felt, per turn: the first content on the screen, and the whole turn. */
    public record TurnStats(long turns, long failures, long firstByteP50Ms, long firstByteMaxMs,
                            long totalP50Ms) {
    }

    /**
     * What the product wrote to disk: the disk is a resource like the model call and the gate.
     * {@code writes} counts rows that produced bytes; a turn with an empty surface is {@code skipped},
     * not a write — otherwise the number would flatter itself.
     */
    public record StorageStats(long writes, long skipped, long bytes, long slowestMs) {
    }

    /** Drafts the analysis loop produced: the number a person's inaction is measured against. */
    public record ProposalStats(long drafted, long lastEvidence) {
    }

    public record Report(long toolCalls, long toolOk, double toolSuccessRate, long llmCalls,
                         List<ToolRow> tools, List<ModelRow> models, long reviewMedianMs,
                         long reviewMaxMs, List<WaitRow> waits, TurnStats turns, StorageStats storage,
                         ProposalStats proposals) {
    }

    /** The units column is "k=v k=v"; the prompt size is the one number worth showing per model. */
    private static String kindIn(String refs) {
        if (refs != null) {
            int at = refs.indexOf("kind=");
            if (at >= 0) {
                String rest = refs.substring(at + 5);
                int end = rest.indexOf(' ');
                return end < 0 ? rest : rest.substring(0, end);
            }
        }
        return "?";
    }

    private static long numberIn(String units, String key) {
        if (units == null) {
            return 0;
        }
        for (String part : units.split(" ")) {
            if (part.startsWith(key + "=")) {
                try {
                    return Long.parseLong(part.substring(key.length() + 1));
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
        }
        return 0;
    }

    /** The turn as the browser saw it: first content, then the whole. */
    static TurnStats turns(Db db) {
        List<Long> first = new ArrayList<>();
        List<Long> total = new ArrayList<>();
        long turns = 0;
        long failures = 0;
        try (var rs = db.query("SELECT outcome, ms, units FROM events WHERE kind='request'")) {
            while (rs.next()) {
                turns++;
                if (!"ok".equals(rs.getString(1))) {
                    failures++;
                }
                long by = rs.getLong(2);
                // A 0 ms first byte is a measurement; -1 is "nothing ever arrived".
                if (by >= 0) {
                    first.add(by);
                }
                long all = numberIn(rs.getString(3), "totalMs");
                if (all > 0) {
                    total.add(all);
                }
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
        return new TurnStats(turns, failures, median(first), max(first), median(total));
    }

    /** One row per write; bytes and the slowest write, because those are what a disk costs. */
    static StorageStats storage(Db db) {
        long writes = 0;
        long skipped = 0;
        long bytes = 0;
        long slowest = 0;
        try (var rs = db.query("SELECT outcome, ms, units FROM events WHERE kind='storage'")) {
            while (rs.next()) {
                if ("written".equals(rs.getString(1))) {
                    writes++;
                    slowest = Math.max(slowest, rs.getLong(2));
                    bytes += numberIn(rs.getString(3), "bytes");
                } else {
                    skipped++;
                }
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
        return new StorageStats(writes, skipped, bytes, slowest);
    }

    /**
     * ADR-0016: every answer leaves a row, so the page can say how many decisions were taken, against what, and
     * how many were refused. The rejection rate is the only direct evidence that the gate is a gate: a quarter of
     * approvals with no refusals is a signature routine, however good the form looks.
     */
    public static AttestationStats attestations(Db db) {
        long approved = 0;
        long rejected = 0;
        long signed = 0;
        String last = null;
        java.util.List<Long> readMs = new java.util.ArrayList<>();
        try (var rs = db.query("SELECT refs, outcome FROM events WHERE kind='attestation' ORDER BY ts")) {
            while (rs.next()) {
                String refs = rs.getString(1);
                String outcome = rs.getString(2);
                if ("reject".equals(outcome)) {
                    rejected++;
                } else if ("sign".equals(outcome)) {
                    signed++;
                } else {
                    approved++;
                }
                if (refs != null) {
                    int at = refs.indexOf("hash=");
                    if (at >= 0) {
                        String rest = refs.substring(at + 5).strip();
                        int space = rest.indexOf(' ');
                        last = space > 0 ? rest.substring(0, space) : rest;
                    }
                    int rm = refs.indexOf("readingMs=");
                    if (rm >= 0) {
                        String rest = refs.substring(rm + 10).strip();
                        int space = rest.indexOf(' ');
                        try {
                            long v = Long.parseLong(space > 0 ? rest.substring(0, space) : rest);
                            if (v >= 0) {
                                readMs.add(v);
                            }
                        } catch (NumberFormatException ignored) {
                            // a malformed reading time is not a measurement; it does not get to move the median
                        }
                    }
                }
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
        java.util.Collections.sort(readMs);
        // the lower middle of an even count: a median that rounds up would flatter a slow reader
        long median = readMs.isEmpty() ? -1 : readMs.get((readMs.size() - 1) / 2);
        long answers = approved + rejected;
        return new AttestationStats(approved, rejected, signed, last, median,
                answers == 0 ? -1 : Math.round(100.0 * rejected / answers));
    }

    /**
     * How many answers this instance recorded, how many were refusals, and how long a person looked before
     * answering. {@code medianReadMs} is -1 when no answer carried a reading time, never 0: an unmeasured
     * interval is not a fast one.
     */
    public record AttestationStats(long approved, long rejected, long signed, String lastHash, long medianReadMs,
                                   long rejectionPercent) {
    }

    /**
     * Policy refusals, by budget. The spend cell of the adversary matrix asks "how much can be spent before
     * something says no"; until this existed, the answer was a reason string in a log nobody counted.
     */
    /**
     * Actions taken after the session had read something nobody vouches for — the poisoned channel's number.
     *
     * <p>It is not a verdict: the system does not know whether the file contained an instruction. It knows the call
     * happened after a read, and that is the only honest claim a log can make. A refusal would need a mechanism
     * that reads intent, and pretending to have one is the failure this product exists to avoid.
     */
    public record Tainted(long withSources, long total, long denied) {
        public long share() {
            return total == 0 ? 0 : Math.round(100.0 * withSources / total);
        }
    }

    public static Tainted taintedActions(Db db) {
        long total = 0;
        long withSources = 0;
        long denied = 0;
        try (var rs = db.query("SELECT refs, outcome FROM events WHERE kind='tool.result'")) {
            while (rs.next()) {
                total++;
                String refs = rs.getString(1);
                boolean has = false;
                if (refs != null) {
                    int at = refs.indexOf("sources=");
                    if (at >= 0) {
                        String rest = refs.substring(at + 8).strip();
                        int space = rest.indexOf(' ');
                        String value = space > 0 ? rest.substring(0, space) : rest;
                        has = !value.isBlank() && !"null".equals(value);
                    }
                }
                if (has) {
                    withSources++;
                    if ("policy".equals(rs.getString(2))) {
                        denied++;
                    }
                }
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
        return new Tainted(withSources, total, denied);
    }

    public static Map<String, Long> policyRefusals(Db db) {
        Map<String, Long> out = new java.util.LinkedHashMap<>();
        try (var rs = db.query("SELECT refs FROM events WHERE kind='tool.result' AND outcome='policy'")) {
            while (rs.next()) {
                String refs = rs.getString(1);
                String budget = "unknown";
                if (refs != null) {
                    int at = refs.indexOf("budget=");
                    if (at >= 0) {
                        String rest = refs.substring(at + 7).strip();
                        int space = rest.indexOf(' ');
                        budget = (space > 0 ? rest.substring(0, space) : rest);
                        if (budget.isBlank()) {
                            budget = "unknown";
                        }
                    }
                }
                out.merge(budget, 1L, Long::sum);
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
        return out;
    }

    static ProposalStats proposals(Db db) {
        long drafted = 0;
        long last = 0;
        try (var rs = db.query("SELECT units FROM events WHERE kind='proposal' ORDER BY ts")) {
            while (rs.next()) {
                drafted++;
                last = numberIn(rs.getString(1), "evidence");
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
        return new ProposalStats(drafted, last);
    }

    private static long median(List<Long> values) {
        if (values.isEmpty()) {
            return 0;
        }
        List<Long> sorted = new ArrayList<>(values);
        sorted.sort(Long::compareTo);
        return sorted.get(sorted.size() / 2);
    }

    private static long max(List<Long> values) {
        return values.isEmpty() ? 0 : java.util.Collections.max(values);
    }

    private static long promptTokens(String units) {
        if (units == null) {
            return 0;
        }
        for (String part : units.split(" ")) {
            if (part.startsWith("promptTokens=")) {
                try {
                    return Long.parseLong(part.substring("promptTokens=".length()));
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
        }
        return 0;
    }

    public Report toolResults(Db db) {
        Map<String, long[]> counts = new LinkedHashMap<>();
        Map<String, Double> ms = new LinkedHashMap<>();
        for (Object[] row : db.bySubject("tool.result")) {
            String tool = (String) row[0];
            String outcome = (String) row[1];
            long n = (Long) row[2];
            double avg = (Double) row[3];
            long[] c = counts.computeIfAbsent(tool, k -> new long[4]);
            switch (outcome == null ? "" : outcome) {
                case "ok" -> c[0] += n;
                case "schema" -> c[1] += n;
                case "policy" -> c[2] += n;
                default -> c[3] += n;
            }
            ms.merge(tool, avg * n, Double::sum);
        }
        List<ToolRow> rows = new ArrayList<>();
        long allOk = 0;
        long all = 0;
        for (var e : counts.entrySet()) {
            long[] c = e.getValue();
            long total = c[0] + c[1] + c[2] + c[3];
            all += total;
            allOk += c[0];
            rows.add(new ToolRow(e.getKey(), total, c[0], c[1], c[2], c[3],
                    total == 0 ? 0 : (double) c[0] / total, total == 0 ? 0 : ms.get(e.getKey()) / total));
        }
        // Ties are broken by name: an unstable order makes a report unreproducible.
        rows.sort(java.util.Comparator.comparingDouble(ToolRow::successRate)
                .thenComparing(ToolRow::tool));

        List<ModelRow> models = new ArrayList<>();
        for (Object[] row : db.bySubject("llm")) {
            models.add(new ModelRow((String) row[0], (Long) row[2], (Double) row[3],
                    promptTokens(row.length > 4 ? (String) row[4] : null)));
        }
        models.sort(java.util.Comparator.comparingLong(ModelRow::calls).reversed()
                .thenComparing(ModelRow::model));

        long llmCalls = 0;
        for (ModelRow m : models) {
            llmCalls += m.calls();
        }
        List<WaitRow> waits = new ArrayList<>();
        List<Long> allWaits = new ArrayList<>();
        try (var rs = db.query("SELECT subject, ms, refs FROM events WHERE kind='review' "
                + "ORDER BY ms DESC LIMIT 20")) {
            while (rs.next()) {
                long waited = rs.getLong(2);
                String kind = kindIn(rs.getString(3));
                waits.add(new WaitRow(rs.getString(1), waited, kind));
                allWaits.add(waited);
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
        allWaits.sort(Long::compareTo);
        long median = allWaits.isEmpty() ? 0 : allWaits.get(allWaits.size() / 2);
        long max = allWaits.isEmpty() ? 0 : allWaits.get(allWaits.size() - 1);

        return new Report(all, allOk, all == 0 ? 0 : (double) allOk / all, llmCalls, rows, models,
                median, max, waits, turns(db), storage(db), proposals(db));
    }
}
