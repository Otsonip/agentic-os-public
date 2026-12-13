package fi.otsonip.agentic.core.policy;

import java.util.List;
import java.util.Locale;

/**
 * Whether a write has to say what it is based on.
 *
 * <p>The default is <b>all</b> writes: a change that names no evidence is a change nobody can review afterwards,
 * and the cheapest moment to ask is before it happens. An installation that finds this too heavy sets
 * {@code agentic.evidence=irreversible}, and then only the tools in {@link Irreversible#TOOLS} must bring evidence.
 *
 * <p>The evidence itself is the same shape the approval gate uses: a kind from the independent list, a reference
 * and a hash. A claim without one is a description, and a hash over the producer's own words is not evidence —
 * that rule already exists in {@code Attestation}, and this class reuses it rather than restating it.
 */
public final class EvidenceRule {

    public enum Mode {
        ALL, IRREVERSIBLE;

        public static Mode parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return ALL;
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "all" -> ALL;
                case "irreversible" -> IRREVERSIBLE;
                default -> throw new IllegalArgumentException(
                        "agentic.evidence must be 'all' or 'irreversible', not '" + raw + "'");
            };
        }
    }

    /** The minimum a write must bring: a sentence, and one reference pinned by a hash. */
    public record Evidence(String kind, String ref, String hash) {
    }

    private EvidenceRule() {
    }

    public static boolean requiredFor(String tool, Mode mode) {
        return mode == Mode.ALL || Irreversible.isIrreversible(tool);
    }

    /**
     * @return null when the call may proceed, or the reason it may not. The reason names what was missing and what
     *         would have been accepted, because a refusal a caller cannot act on is a wall.
     */
    public static String refusal(String tool, String claim, List<Evidence> evidence, Mode mode) {
        return refusal(tool, claim, evidence, mode, false);
    }

    /**
     * The same rule, plus provenance: a write made after the session read something nobody vouches for needs a
     * person's entry among its evidence ({@code kind=review}), not only a machine's.
     *
     * <p>The decision (2026-12-09, delegated): record and require approval, do not refuse outright. A blanket
     * refusal after any read would make the system unpredictable, and unpredictability is its own failure mode.
     */
    public static String refusal(String tool, String claim, List<Evidence> evidence, Mode mode, boolean tainted) {
        if (!requiredFor(tool, mode)) {
            return null;
        }
        if (tainted && evidence != null && evidence.stream()
                .noneMatch(e -> e != null && "review".equalsIgnoreCase(String.valueOf(e.kind()).trim()))) {
            return "policy: '" + tool + "' writes after the session read untrusted content; the evidence needs a"
                    + " person's entry (kind=review) as well as a machine's, because the instruction it follows may"
                    + " have come from the file";
        }
        if (claim == null || claim.strip().length() < 10) {
            return "policy: '" + tool + "' changes state and carries no claim; say in one sentence what this write"
                    + " is based on (agentic.evidence=" + mode.name().toLowerCase(Locale.ROOT) + ")";
        }
        if (evidence == null || evidence.isEmpty()) {
            return "policy: '" + tool + "' carries a claim but no evidence; name a source the producer does not"
                    + " control (" + String.join(", ", INDEPENDENT) + ") with a hash";
        }
        for (Evidence e : evidence) {
            if (e == null || e.kind() == null || e.ref() == null || e.ref().isBlank()) {
                return "policy: evidence for '" + tool + "' has no kind or no reference";
            }
            if (e.hash() == null || e.hash().strip().length() < 8) {
                return "policy: evidence " + e.kind() + ":" + e.ref() + " for '" + tool + "' is not pinned by a hash";
            }
            if (!INDEPENDENT.contains(e.kind().strip().toLowerCase(Locale.ROOT))) {
                return "policy: evidence for '" + tool + "' cites '" + e.kind() + "', which is the producer's own"
                        + " word; accepted: " + String.join(", ", INDEPENDENT);
            }
        }
        return null;
    }

    /** Kept in step with {@code Attestation.INDEPENDENT_KINDS}; the test asserts they are equal. */
    public static final List<String> INDEPENDENT =
            List.of("ledger", "test", "commit", "file", "egress", "review", "docs");
}
