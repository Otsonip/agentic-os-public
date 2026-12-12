package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;

import java.time.Instant;
import java.util.Map;

/**
 * Proposals are a resource too: one was drafted, and later — or never — a person made something of it.
 *
 * <p>Why a row and not a log line: the analysis loop's weak point is the gap between "the system noticed"
 * and "a person acted". Without a count, a proposal that nobody read looks exactly like a proposal that
 * was never made. The row carries the number of measurements behind the draft, so an empty draft cannot
 * be counted as work.
 */
public final class ProposalLedger {

    private ProposalLedger() {
    }

    /** One draft, once, with the size of the evidence it stands on. */
    public static void drafted(Db db, Instant at, String actor, String title, int evidenceCount) {
        if (db == null) {
            return;
        }
        String subject = title == null || title.isBlank() ? "(untitled)" : title.strip();
        if (subject.length() > 120) {
            subject = subject.substring(0, 117) + "…";
        }
        db.eventAt(at, "proposal", actor == null ? "agent" : actor, subject, "drafted", 0,
                Map.of("from", "ledger"),
                Map.of("evidence", Math.max(0, evidenceCount)),
                evidenceCount == 0 ? "a draft with no measurements behind it" : null);
    }
}
