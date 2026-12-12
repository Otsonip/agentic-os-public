package fi.otsonip.agentic.core.telemetry;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * G5: the summary a suggestion would stand on. Numbers here are asserted, not eyeballed, because
 * the whole point of telemetry is that a proposal can cite it.
 */
class UsageSummaryTest {

    private static Map<String, Object> call(String tool, boolean ok, long ms, String ts) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("tool", tool);
        row.put("ok", ok);
        row.put("ms", ms);
        row.put("ts", ts);
        return row;
    }

    private static List<Map<String, Object>> rows() {
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(call("ui.render", true, 10, "2026-12-05T10:00:00Z"));
        rows.add(call("ui.render", true, 30, "2026-12-05T10:01:00Z"));
        rows.add(call("ui.render", false, 20, "2026-12-06T09:00:00Z"));
        rows.add(call("simulate.run", true, 4, "2026-12-05T09:00:00Z"));
        return rows;
    }

    @Test
    @SuppressWarnings("unchecked")
    void perToolCountsAndMedian() {
        Map<String, Object> summary = UsageSummary.of(rows());
        List<Map<String, Object>> tools = (List<Map<String, Object>>) summary.get("tools");

        assertEquals(2, tools.size());
        Map<String, Object> render = tools.get(0);
        assertEquals("ui.render", render.get("tool"), "most used first");
        assertEquals(3, render.get("calls"));
        assertEquals(2L, render.get("ok"));
        assertEquals(1L, render.get("failed"));
        assertEquals(20L, render.get("medianMs"), "median of 10, 20, 30 — not the mean");
        assertEquals("2026-12-06T09:00:00Z", render.get("lastUsed"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void totalsAndRecordCount() {
        Map<String, Object> summary = UsageSummary.of(rows());

        assertEquals(4, summary.get("records"));
        assertEquals(4L, summary.get("calls"));
        assertEquals(1L, summary.get("failed"));

        List<Map<String, Object>> tools = (List<Map<String, Object>>) summary.get("tools");
        assertEquals("simulate.run", tools.get(1).get("tool"));
        assertEquals(4L, tools.get(1).get("medianMs"));
    }

    @Test
    void anEmptyLogIsAnEmptySummaryNotAnError() {
        Map<String, Object> summary = UsageSummary.of(List.of());

        assertEquals(0, summary.get("records"));
        assertEquals(0L, summary.get("calls"));
        assertEquals(List.of(), summary.get("tools"));
    }

    @Test
    void recordsWithoutAToolAreIgnored() {
        List<Map<String, Object>> rows = new ArrayList<>(rows());
        rows.add(call(null, true, 5, "2026-12-06T10:00:00Z"));
        rows.add(call("  ", true, 5, "2026-12-06T10:00:00Z"));

        Map<String, Object> summary = UsageSummary.of(rows);

        assertEquals(6, summary.get("records"), "they are still records");
        assertEquals(4L, summary.get("calls"), "but they are not calls of any tool");
    }

    @Test
    void anEvenCountMedianIsTheMeanOfTheMiddleTwo() {
        assertEquals(15L, UsageSummary.median(List.of(10L, 20L)));
        assertEquals(20L, UsageSummary.median(List.of(10L, 20L, 30L)));
        assertEquals(0L, UsageSummary.median(List.of()));
    }
}
