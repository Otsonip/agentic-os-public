package fi.otsonip.agentic.core.policy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AT2: what a role may decide on its own, written down in a file a human can read.
 *
 * <p>The default is the important part. A role that has no rule is not trusted by accident: it is
 * {@link Verdict#DENY}ed for anything outside its own area and cannot approve a gate at all, which
 * is why AT1's scheduled runs still stop for a human until someone writes a rule saying otherwise.
 *
 * <p>Rules are per role, and they grant two separate things: acting inside a set of areas (up to a
 * risk level), and approving gates. Bundling them would mean that letting an agent write code also
 * let it sign off on its own work.
 */
public final class AutonomyPolicy {

    private static final Logger log = LoggerFactory.getLogger(AutonomyPolicy.class);

    public enum Verdict {ALLOW, ESCALATE, DENY}

    /** What is being decided, and how bad it is if the decision is wrong. */
    public enum Action {
        /** Do work inside an area. */
        ACT,
        /** Pass a human approval gate. */
        APPROVE_GATE
    }

    public record Rule(String role, List<String> areas, int maxRisk, boolean mayApproveGates) {
        public Rule {
            areas = areas == null ? List.of() : List.copyOf(areas);
        }
    }

    public record Decision(Verdict verdict, String reason) {
    }

    private final Map<String, Rule> rules = new LinkedHashMap<>();

    public AutonomyPolicy(List<Rule> rules) {
        for (Rule rule : rules == null ? List.<Rule>of() : rules) {
            this.rules.put(rule.role(), rule);
        }
    }

    public static AutonomyPolicy empty() {
        return new AutonomyPolicy(List.of());
    }

    /**
     * The one question this class exists to answer. A verdict always carries its reason, because a
     * refusal nobody can explain is indistinguishable from a bug.
     */
    public Decision decide(String role, String area, Action action, int risk) {
        String who = role == null || role.isBlank() ? "(tuntematon rooli)" : role;
        Rule rule = rules.get(role);
        if (rule == null) {
            return new Decision(Verdict.DENY,
                    who + ": no autonomy rule, so no authority to decide");
        }
        boolean inArea = rule.areas().contains(area) || rule.areas().contains("*");
        if (!inArea) {
            return new Decision(Verdict.DENY,
                    who + ": the area " + area + " is not its own (" + String.join(", ", rule.areas()) + ")");
        }
        if (risk > rule.maxRisk()) {
            return new Decision(Verdict.ESCALATE,
                    who + ": risk " + risk + " is above the limit " + rule.maxRisk());
        }
        if (action == Action.APPROVE_GATE && !rule.mayApproveGates()) {
            return new Decision(Verdict.ESCALATE,
                    who + ": may act in its own area but may not sign off on gates");
        }
        return new Decision(Verdict.ALLOW, who + ": " + action + " alueella " + area + " (riski " + risk + ")");
    }

    public List<Rule> rules() {
        return new ArrayList<>(rules.values());
    }

    // ---- the file ----------------------------------------------------------------------------

    /** {@code data/autonomy.json}; a missing file means the default, which permits nothing extra. */
    public static AutonomyPolicy load(Path file) {
        if (!Files.exists(file)) {
            return empty();
        }
        try {
            Map<?, ?> root = new ObjectMapper().readValue(file.toFile(), Map.class);
            List<Rule> parsed = new ArrayList<>();
            if (root.get("roles") instanceof List<?> rows) {
                for (Object row : rows) {
                    Map<?, ?> m = (Map<?, ?>) row;
                    List<String> areas = new ArrayList<>();
                    if (m.get("areas") instanceof List<?> a) {
                        for (Object area : a) {
                            areas.add(String.valueOf(area));
                        }
                    }
                    parsed.add(new Rule(String.valueOf(m.get("role")), areas,
                            m.get("maxRisk") instanceof Number n ? n.intValue() : 0,
                            Boolean.TRUE.equals(m.get("mayApproveGates"))));
                }
            }
            return new AutonomyPolicy(parsed);
        } catch (IOException | RuntimeException e) {
            // A broken policy must fail closed: an unreadable file means nobody gets extra rights.
            log.error("autonomy.json could not be read ({}): {}", file, e.toString());
            return empty();
        }
    }

    public void save(Path file) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Rule rule : rules.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("role", rule.role());
            row.put("areas", rule.areas());
            row.put("maxRisk", rule.maxRisk());
            row.put("mayApproveGates", rule.mayApproveGates());
            rows.add(row);
        }
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            new ObjectMapper().writeValue(tmp.toFile(), Map.of("roles", rows));
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomic) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.error("autonomy.json could not be written: {}", e.toString());
        }
    }
}
