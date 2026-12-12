package fi.otsonip.agentic.app.coord;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * ADR-0016: an approval is a claim about evidence, so the evidence is frozen and hashed.
 *
 * <p>What a gate used to record was four fields — who, what step, its title, its role. That answers "who
 * approved", never "what were they shown". A person can only carry responsibility for something that exists
 * as an object, so the object is this: a claim, the evidence for it, the sentence that would make it false,
 * what undoing it costs, and what was not checked at all.
 *
 * <p>Two rules make it more than a form. First, <b>evidence must come from a source the producer does not
 * control</b> — the ledger, a test run, a commit, a file hash — never from the model's own description of
 * what it did; an evidence row without an independent reference is a quotation, not a proof. Second,
 * <b>the falsifier is mandatory</b>: the one field a person reads in thirty seconds is not what was done,
 * but what would make it wrong.
 *
 * @param claim          one sentence that can be false
 * @param evidence       where the claim can be checked, with a hash per item
 * @param falsifier      what would make the claim false, concretely
 * @param reversibility  the undo path, or the word irreversible and why
 * @param residual       what was not checked; may not be empty, because "nothing" is not an answer
 * @param producedBy     the agents that assembled the package — never the person
 * @param approvedBy     the person who answers for it
 */
public record Attestation(String claim,
                          List<Evidence> evidence,
                          String falsifier,
                          String reversibility,
                          List<String> residual,
                          List<String> producedBy,
                          String approvedBy) {

    /** One checkable item: what kind of evidence, where it is, and the hash that pins it. */
    public record Evidence(String kind, String ref, String hash) {
    }

    private static final List<String> TAUTOLOGIES = List.of(
            "false", "it is wrong", "if the code is broken", "if it does not work", "n/a", "none");
    private static final List<String> EMPTY_RESIDUAL = List.of("nothing", "none", "nothing found", "n/a");

    /**
     * Everything that would make this package refused. Empty means the gate may record it.
     *
     * <p>The list is returned rather than thrown so a caller can show all of it at once — a person fixing a
     * package should not have to resubmit six times to learn six rules.
     */
    /**
     * The sources a claim may be pinned to. Each one is something the producer of the claim does not write:
     * a ledger row, a test run, a commit, a file hash, an egress verdict, a review entry.
     */
    public static final java.util.List<String> INDEPENDENT_KINDS =
            java.util.List.of("ledger", "test", "commit", "file", "egress", "review", "docs");

    public List<String> errors() {
        List<String> errors = new ArrayList<>();
        if (blank(claim) || claim.strip().length() < 10) {
            errors.add("the claim is missing or shorter than a sentence");
        }
        if (evidence == null || evidence.isEmpty()) {
            errors.add("there is no evidence: a claim without a reference is a description");
        } else {
            for (int i = 0; i < evidence.size(); i++) {
                Evidence e = evidence.get(i);
                String where = "evidence[" + i + "]";
                if (e == null || blank(e.kind()) || blank(e.ref())) {
                    errors.add(where + " has no kind or no reference");
                } else if (blank(e.hash()) || e.hash().strip().length() < 8) {
                    errors.add(where + " (" + e.ref() + ") is not pinned by a hash");
                } else if (!INDEPENDENT_KINDS.contains(e.kind().strip().toLowerCase())) {
                    // The deceiver's whole method: cite yourself, plausibly. A kind that names the producer is the
                    // producer's own word, whatever the hash says.
                    errors.add(where + " cites '" + e.kind() + "', which is the producer's own word; name a source"
                            + " the producer does not control (" + String.join(", ", INDEPENDENT_KINDS) + ")");
                }
            }
        }
        if (blank(falsifier) || falsifier.strip().length() < 20) {
            errors.add("the falsifier is missing or too short to check");
        } else if (TAUTOLOGIES.contains(falsifier.strip().toLowerCase())) {
            errors.add("the falsifier is a tautology: name what would actually refute the claim");
        }
        if (blank(reversibility)) {
            errors.add("reversibility is missing: an undo path, or the word irreversible and why");
        }
        if (residual == null || residual.isEmpty()) {
            errors.add("residual is empty: say what was not checked");
        } else if (residual.stream().allMatch(r -> r != null && EMPTY_RESIDUAL.contains(r.strip().toLowerCase()))) {
            errors.add("residual says \"nothing\": that is not an answer a reviewer can trust");
        }
        if (producedBy == null || producedBy.isEmpty()) {
            errors.add("producedBy is empty: name the agent that assembled the package");
        }
        if (blank(approvedBy)) {
            errors.add("approvedBy is empty: an approval is a person");
        }
        return errors;
    }

    /**
     * True when the claim says the act cannot be undone.
     *
     * <p>This is a property of the claim, not a verdict: how many people must sign for it is
     * {@link ApprovalPolicy}'s decision, because a single-operator install cannot produce a second person.
     */
    public boolean irreversible() {
        return reversibility != null && reversibility.strip().toLowerCase().startsWith("irreversible");
    }

    public boolean complete() {
        return errors().isEmpty();
    }

    /**
     * The identity of the package: the same claim and the same evidence give the same hash, and changing any
     * of them gives a different one. The signer is deliberately not part of it — the package is what was
     * approved, not who approved it.
     */
    public String hash() {
        StringBuilder sb = new StringBuilder();
        sb.append(claim == null ? "" : claim.strip()).append('\u0000');
        sb.append(falsifier == null ? "" : falsifier.strip()).append('\u0000');
        sb.append(reversibility == null ? "" : reversibility.strip()).append('\u0000');
        if (residual != null) {
            for (String r : residual) {
                sb.append(r == null ? "" : r.strip()).append('\u0001');
            }
        }
        sb.append('\u0000');
        if (evidence != null) {
            for (Evidence e : evidence) {
                sb.append(e == null ? "" : (e.kind() + ":" + e.ref() + ":" + e.hash()).strip()).append('\u0001');
            }
        }
        sb.append('\u0000');
        if (producedBy != null) {
            for (String p : producedBy) {
                sb.append(p == null ? "" : p.strip()).append('\u0001');
            }
        }
        return "sha256:" + sha256(sb.toString()).substring(0, 32);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
