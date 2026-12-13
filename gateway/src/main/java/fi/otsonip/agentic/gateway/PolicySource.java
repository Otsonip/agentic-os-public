package fi.otsonip.agentic.gateway;

import fi.otsonip.agentic.core.egress.EgressGrants;
import fi.otsonip.agentic.core.egress.EgressPolicy;

import java.util.ArrayList;
import java.util.List;

/**
 * The allowlist plus whatever has been approved for a window.
 *
 * <p>Read per decision, not per process: a grant written by the app is in force on the next connection,
 * and one that expires stops working without a restart. The cost is a file stat when the grants file
 * exists, which is cheaper than a wrong answer about what is allowed.
 */
public final class PolicySource {

    private final EgressPolicy base;
    private final EgressGrants grants;

    public PolicySource(EgressPolicy base, EgressGrants grants) {
        this.base = base == null ? EgressPolicy.denyAll() : base;
        this.grants = grants;
    }

    public EgressPolicy current() {
        if (grants == null) {
            return base;
        }
        List<EgressPolicy.Rule> rules = new ArrayList<>(base.rules());
        for (EgressPolicy.Rule rule : grants.activeRules()) {
            rules.add(rule);
        }
        return EgressPolicy.of(rules);
    }

    public String describe() {
        return current().describe();
    }
}
