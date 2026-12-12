package fi.otsonip.agentic.app.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One question, three files: <i>what did this system do to the outside world?</i>
 *
 * <p>Three enforcers write, all of them as a side effect of doing the thing rather than as a call from
 * the caller:
 *
 * <ul>
 *   <li>{@code data/audit.log} — tool calls, JSON lines (governance);</li>
 *   <li>{@code data/integrations-audit.log} — broker calls to an integration;</li>
 *   <li>{@code data/egress-audit.log} — sandbox connections through the gateway.</li>
 * </ul>
 *
 * <p>They were written by three teams of one at different times, so the shapes differ; this reader is
 * the one place that knows all three. A line it cannot parse is skipped, not fatal — an audit page that
 * disappears because one line is malformed is worse than a page missing one row.
 */
public final class NetworkLog {

    /** One event, whichever file it came from. */
    public record Row(Instant ts, String kind, String actor, String target, String verdict, String reason,
                      long bytes, long ms) {

        public boolean denied() {
            return "deny".equals(verdict);
        }
    }

    private static final Pattern EGRESS_TARGET = Pattern.compile("target=(\"[^\"]*\"|\\S+)");
    private static final Pattern EGRESS_ACTOR = Pattern.compile("actor=(\"[^\"]*\"|\\S+)");
    private static final Pattern VERDICT = Pattern.compile("verdict=(allow|deny)");
    private static final Pattern KIND = Pattern.compile("kind=(\\w+)");

    private final Path dataDir;
    private final ObjectMapper mapper = new ObjectMapper();

    public NetworkLog(Path dataDir) {
        this.dataDir = dataDir;
    }

    public List<Row> recent(int limit) {
        List<Row> rows = new ArrayList<>();
        rows.addAll(toolCalls());
        rows.addAll(integrations());
        rows.addAll(egress());
        rows.sort(Comparator.comparing(Row::ts, Comparator.nullsLast(Comparator.naturalOrder())).reversed());
        return rows.size() <= limit ? rows : new ArrayList<>(rows.subList(0, limit));
    }

    /** Totals for the header: how many of each, and how many were refused. */
    public record Summary(int total, int tools, int integrations, int egress, int denied) {

        public int dns() {
            return total - tools - integrations - egress;
        }
    }

    public Summary summarise(List<Row> rows) {
        int tools = 0;
        int integrations = 0;
        int egress = 0;
        int denied = 0;
        for (Row r : rows) {
            switch (r.kind()) {
                case "tool" -> tools++;
                case "integration" -> integrations++;
                case "egress" -> egress++;
                default -> {
                }
            }
            if (r.denied()) {
                denied++;
            }
        }
        return new Summary(rows.size(), tools, integrations, egress, denied);
    }

    private List<Row> toolCalls() {
        List<Row> out = new ArrayList<>();
        for (String line : lines("audit.log")) {
            try {
                JsonNode n = mapper.readTree(line);
                String decision = n.path("decision").asText("ALLOW");
                out.add(new Row(instant(n.path("ts").asText(null)), "tool",
                        n.path("agent").asText(n.path("session").asText("-")),
                        n.path("tool").asText("-"),
                        "ALLOW".equalsIgnoreCase(decision) ? "allow" : "deny",
                        n.path("reason").asText(""),
                        0, n.path("ms").asLong(0)));
            } catch (IOException e) {
                // a half-written line is not a page-level failure
            }
        }
        return out;
    }

    private List<Row> integrations() {
        List<Row> out = new ArrayList<>();
        for (String line : lines("integrations-audit.log")) {
            String[] parts = line.split("\\s+");
            if (parts.length < 3) {
                continue;
            }
            int status = 0;
            long bytes = 0;
            for (String p : parts) {
                if (p.startsWith("status=")) {
                    status = (int) number(p.substring(7));
                } else if (p.startsWith("bytes=")) {
                    bytes = number(p.substring(6));
                }
            }
            String reason = line.contains("no token") ? "no token"
                    : status == 0 ? "no call" : "status " + status;
            out.add(new Row(instant(parts[0]), "integration",
                    parts.length > 1 ? parts[1].split("\\.")[0] : "-",
                    parts.length > 1 ? parts[1] : "-",
                    status >= 200 && status < 300 ? "allow" : "deny", reason, bytes, 0));
        }
        return out;
    }

    private List<Row> egress() {
        List<Row> out = new ArrayList<>();
        for (String line : lines("egress-audit.log")) {
            Matcher verdict = VERDICT.matcher(line);
            if (!verdict.find()) {
                continue;
            }
            Matcher kind = KIND.matcher(line);
            out.add(new Row(instant(line.split(" ")[0]), kind.find() ? kind.group(1) : "egress",
                    group(EGRESS_ACTOR, line), group(EGRESS_TARGET, line),
                    verdict.group(1), quoted(line, "reason"), number(after(line, "bytes=")),
                    number(after(line, "ms="))));
        }
        return out;
    }

    private List<String> lines(String name) {
        Path file = dataDir.resolve(name);
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return List.of();
        }
    }

    private static String group(Pattern pattern, String line) {
        Matcher m = pattern.matcher(line);
        return m.find() ? m.group(1).replace("\"", "") : "-";
    }

    private static String quoted(String line, String key) {
        int i = line.indexOf(key + "=\"");
        if (i < 0) {
            return "";
        }
        int start = i + key.length() + 2;
        int end = line.indexOf('"', start);
        return end < 0 ? line.substring(start) : line.substring(start, end);
    }

    private static String after(String line, String key) {
        int i = line.indexOf(key);
        if (i < 0) {
            return "";
        }
        int start = i + key.length();
        int end = start;
        while (end < line.length() && (Character.isDigit(line.charAt(end)) || line.charAt(end) == '-')) {
            end++;
        }
        return line.substring(start, end);
    }

    private static long number(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Instant instant(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(s.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }
}
