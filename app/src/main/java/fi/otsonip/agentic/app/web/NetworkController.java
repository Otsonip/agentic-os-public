package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.ops.NetworkLog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The page that answers "what did it do to the outside world" — tool calls, integration calls and
 * sandbox egress in one list, because they are three answers to one question.
 *
 * <p>Append-only files, read-only view: this page has no writes, and that is deliberate. An audit
 * surface that can be edited from the browser is not an audit.
 */
@Controller
public class NetworkController {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
            .withZone(ZoneOffset.UTC);

    private final NetworkLog log;
    private final fi.otsonip.agentic.core.egress.EgressGrants grants;

    public NetworkController(@Value("${agentic.data-dir:./data}") String dataDir) {
        this.log = new NetworkLog(Path.of(dataDir));
        this.grants = new fi.otsonip.agentic.core.egress.EgressGrants(
                Path.of(dataDir, "egress-grants.json"));
    }

    @GetMapping("/network")
    public String page(@RequestParam(name = "limit", defaultValue = "200") int limit, Model model) {
        List<NetworkLog.Row> rows = log.recent(Math.max(1, Math.min(1000, limit)));
        NetworkLog.Summary summary = log.summarise(rows);

        List<Map<String, Object>> view = new ArrayList<>();
        for (NetworkLog.Row row : rows) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("when", row.ts() == null ? "—" : WHEN.format(row.ts()));
            r.put("kind", row.kind());
            r.put("actor", row.actor());
            r.put("target", row.target());
            r.put("verdict", row.verdict());
            r.put("denied", row.denied());
            r.put("bytes", row.bytes());
            r.put("ms", row.ms());
            r.put("reason", row.reason());
            if ("egress".equals(row.kind())) {
                String target = row.target() == null ? "" : row.target();
                int colon = target.lastIndexOf(':');
                r.put("host", colon > 0 ? target.substring(0, colon) : target);
                r.put("port", colon > 0 ? target.substring(colon + 1) : "443");
            }
            r.put("approvable", "egress".equals(row.kind()) && row.denied());
            view.add(r);
        }
        model.addAttribute("rows", view);
        model.addAttribute("summary", summary.total() + " events · " + summary.tools() + " tools · "
                + summary.integrations() + " integrations · " + summary.egress() + " egress · "
                + summary.denied() + " denied");
        model.addAttribute("tallies", summary);
        // An approval the person cannot see is an approval they cannot review or take back.
        List<Map<String, Object>> open = new ArrayList<>();
        java.time.Instant now = java.time.Instant.now();
        for (var g : grants.all()) {
            if (!g.activeAt(now)) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("host", g.host());
            row.put("port", g.port());
            row.put("sandbox", g.sandbox());
            row.put("reason", g.reason());
            row.put("minutesLeft", Math.max(0, java.time.Duration.between(now, g.expiresAt()).toMinutes()));
            open.add(row);
        }
        model.addAttribute("grants", open);
        model.addAttribute("active", "network");
        return "network";
    }

    /** The same rows as JSON, for a report or a script. */
    @GetMapping("/api/network")
    @ResponseBody
    public Map<String, Object> api(@RequestParam(name = "limit", defaultValue = "200") int limit) {
        List<NetworkLog.Row> rows = log.recent(Math.max(1, Math.min(1000, limit)));
        Map<String, Object> out = new LinkedHashMap<>();
        List<Map<String, Object>> items = new ArrayList<>();
        for (NetworkLog.Row row : rows) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("ts", row.ts() == null ? null : row.ts().toString());
            r.put("kind", row.kind());
            r.put("actor", row.actor());
            r.put("target", row.target());
            r.put("verdict", row.verdict());
            r.put("reason", row.reason());
            r.put("bytes", row.bytes());
            r.put("ms", row.ms());
            items.add(r);
        }
        out.put("items", items);
        out.put("count", items.size());
        NetworkLog.Summary s = log.summarise(rows);
        out.put("summary", Map.of("total", s.total(), "tools", s.tools(), "integrations", s.integrations(),
                "egress", s.egress(), "denied", s.denied()));
        return out;
    }
}
