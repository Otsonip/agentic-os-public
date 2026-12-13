package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;

/** Reads back the refs a review row carries; the ledger keeps numbers, not payloads. */
final class OpsAlertsProbe {

    private final Db db;

    OpsAlertsProbe(Db db) {
        this.db = db;
    }

    long waited() {
        return db.scalar("SELECT ms FROM events WHERE kind='review' ORDER BY id DESC LIMIT 1");
    }
}
