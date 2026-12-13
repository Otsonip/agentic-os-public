package fi.otsonip.agentic.core.telemetry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * G5: what the system has actually been doing, derived from the audit log it already keeps.
 *
 * <p>Suggestions have to come from evidence, so the first step is not a new writer but a reader:
 * per tool, how often it ran, how often it failed, how long it took, and when it was last used.
 * Pure and deterministic — same records in, same summary out — so the numbers can be asserted and,
 * later, trusted in a proposal.
 *
 * <p>Median rather than mean on purpose: one 30-second Lua budget should not make a tool look slow
 * forever, and an average hides exactly the two cases a suggestion cares about (usually fast with
 * rare stalls).
 */
public final class UsageSummary {

    private UsageSummary() {
    }

    /** @param records audit lines, each with at least {@code tool}, {@code ok} and {@code ms} */
    public static Map<String, Object> of(List<Map<String, Object>> records) {
        Map<String, List<Map<String, Object>>> byTool = new LinkedHashMap<>();
        for (Map<String, Object> record : records) {
            Object tool = record.get("tool");
            if (tool == null || String.valueOf(tool).isBlank()) {
                continue;
            }
            byTool.computeIfAbsent(String.valueOf(tool), k -> new ArrayList<>()).add(record);
        }

        List<Map<String, Object>> tools = new ArrayList<>();
        long totalCalls = 0;
        long totalFailures = 0;
        for (Map.Entry<String, List<Map<String, Object>>> entry : byTool.entrySet()) {
            List<Map<String, Object>> calls = entry.getValue();
            long ok = calls.stream().filter(r -> Boolean.TRUE.equals(r.get("ok"))).count();
            List<Long> times = calls.stream()
                    .map(r -> r.get("ms"))
                    .filter(v -> v instanceof Number)
                    .map(v -> ((Number) v).longValue())
                    .sorted()
                    .toList();
            String last = calls.stream()
                    .map(r -> r.get("ts"))
                    .filter(v -> v != null)
                    .map(String::valueOf)
                    .reduce((a, b) -> a.compareTo(b) >= 0 ? a : b)
                    .orElse("");

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("tool", entry.getKey());
            row.put("calls", calls.size());
            row.put("ok", ok);
            row.put("failed", calls.size() - ok);
            row.put("medianMs", median(times));
            row.put("lastUsed", last);
            tools.add(row);

            totalCalls += calls.size();
            totalFailures += calls.size() - ok;
        }

        // Most used first: the thing a suggestion is most likely to be about.
        tools.sort((a, b) -> {
            // The map holds Integer and Long depending on where it came from; compare as Number.
            int byCalls = Long.compare(((Number) b.get("calls")).longValue(), ((Number) a.get("calls")).longValue());
            return byCalls != 0 ? byCalls : String.valueOf(a.get("tool")).compareTo(String.valueOf(b.get("tool")));
        });

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("records", records.size());
        out.put("tools", tools);
        out.put("calls", totalCalls);
        out.put("failed", totalFailures);
        return out;
    }

    /** The middle value, or the mean of the two middle ones for an even count; 0 when empty. */
    static long median(List<Long> sorted) {
        if (sorted.isEmpty()) {
            return 0;
        }
        int middle = sorted.size() / 2;
        if (sorted.size() % 2 == 1) {
            return sorted.get(middle);
        }
        return (sorted.get(middle - 1) + sorted.get(middle)) / 2;
    }
}
