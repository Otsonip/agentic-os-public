package fi.otsonip.agentic.app.coord;

/**
 * How many distinct people must sign before a gate opens.
 *
 * <p>ADR-0016 says an approval is a claim about evidence; it does not say how many people have to make it.
 * That is an operating decision, and it depends on the installation: a single operator running agentic·os for
 * themselves cannot find a second person at 2 a.m., and a team should not be able to open an irreversible
 * gate with one signature.
 *
 * <p>So the number is a setting ({@code agentic.approval.signers}, environment
 * {@code AGENTIC_APPROVAL_SIGNERS}), it is read once at startup, and it is written into the ledger row of
 * every approval — because a signature is only evidence if the rule it was collected under is recorded with
 * it. A policy that cannot be satisfied (zero or negative) is refused at startup: discovering it at the gate
 * means an approval nobody can complete.
 */
public record ApprovalPolicy(int signersForIrreversible) {

    /** Two, because one signature is not a second pair of eyes. */
    public static final int DEFAULT_SIGNERS = 2;

    public static final ApprovalPolicy DEFAULT = new ApprovalPolicy(DEFAULT_SIGNERS);

    public ApprovalPolicy {
        if (signersForIrreversible < 1 || signersForIrreversible > 9) {
            throw new IllegalArgumentException("agentic.approval.signers must be 1..9, not "
                    + signersForIrreversible + ": a gate nobody can open is not a gate");
        }
    }

    /** Parses the configuration value; a non-number is a configuration error, not a default. */
    public static ApprovalPolicy parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT;
        }
        try {
            return new ApprovalPolicy(Integer.parseInt(raw.trim()));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("agentic.approval.signers is not a number: " + raw, e);
        }
    }

    /** How many signatures this gate needs: the policy applies to irreversible acts, one is enough for the rest. */
    public int requiredFor(Attestation attestation) {
        return attestation != null && attestation.irreversible() ? signersForIrreversible : 1;
    }

    /** True when this installation runs with a single operator, which is a legitimate configuration. */
    public boolean singleOperator() {
        return signersForIrreversible == 1;
    }

    /** One line for the page: the rule in force, not a promise about it. */
    public String describe() {
        return signersForIrreversible == 1
                ? "1 signature opens any gate, including an irreversible one (single-operator install)"
                : signersForIrreversible + " distinct signatures are needed before an irreversible act takes effect";
    }
}
