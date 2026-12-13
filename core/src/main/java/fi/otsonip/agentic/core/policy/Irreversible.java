package fi.otsonip.agentic.core.policy;

import java.util.Set;

/**
 * The tools whose effect cannot be undone, named once.
 *
 * <p>Until now "irreversible" was a word a person could type into an attestation package; the tool itself did not
 * know. That made the rule advisory: a caller who skipped the gate could call the tool and nothing objected. A
 * property of the tool is enforced where the tool runs, which is the only place that matters.
 *
 * <p>Default is deny. A tool that deletes, publishes, spends or leaves the machine is not run because a caller
 * asked nicely; an installation that wants it enables it in configuration, and the ledger records that it did.
 */
public final class Irreversible {

    /** What cannot be undone here: an integration call (it left the machine) and a publish. `host.fs.write`
     * and `sandbox.exec` are not on the list: they are scoped to the workspace, which is what the sandbox is for. */
    public static final Set<String> TOOLS = Set.of(
            "integration.call", // it left the machine: whatever it did there is not ours to undo
            "publish.release");  // a published release cannot be unpublished

    private Irreversible() {
    }

    public static boolean isIrreversible(String tool) {
        return tool != null && TOOLS.contains(tool.trim());
    }

    /**
     * @param allowed whether this installation has enabled irreversible tools at all
     * @return null when the call may proceed, or the reason it may not
     */
    public static String refusal(String tool, boolean allowed) {
        if (!isIrreversible(tool) || allowed) {
            return null;
        }
        return "policy: '" + tool + "' is irreversible and this installation has not enabled irreversible tools"
                + " (agentic.irreversible=allow); an undo is what makes a mistake recoverable, and this call has none";
    }
}
