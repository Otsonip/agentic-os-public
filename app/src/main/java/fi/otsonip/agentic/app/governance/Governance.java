package fi.otsonip.agentic.app.governance;

import fi.otsonip.agentic.app.state.ViewVersions;
import fi.otsonip.agentic.core.policy.PolicyGuard;

/**
 * The three things a tool call needs from the app layer, bundled so {@code Tools} keeps one
 * optional collaborator instead of three.
 *
 * <p>Versions record what was built, the guard bounds what may be attempted, the audit log proves
 * what happened. All three are optional: tests and offline tools construct {@code Tools} without
 * them, and the absence of a policy must never mean "unlimited" in production — the bean is always
 * wired there.
 */
public record Governance(ViewVersions versions, PolicyGuard guard, AuditLog audit) {

    public static Governance of(ViewVersions versions, PolicyGuard guard, AuditLog audit) {
        return new Governance(versions, guard, audit);
    }
}
