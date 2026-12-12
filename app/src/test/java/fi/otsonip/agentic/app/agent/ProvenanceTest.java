package fi.otsonip.agentic.app.agent;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The session half of provenance: it remembers what it read, and a write can name it.
 *
 * <p>The other half — that the audit row carries the sources — is asserted where the row is written, because a
 * session that remembers and a ledger that forgets is the same as neither.
 */
class ProvenanceTest {

    @Test
    void aSessionRemembersTheFilesItReadAndNothingElse() {
        AgentSession session = new AgentSession("s1", "juho");

        session.sawUntrusted("sandbox:notes.md");
        session.sawUntrusted("sandbox:notes.md");
        session.sawUntrusted("");

        assertEquals(1, session.untrusted().size(), "a source is named once, and an empty source is not a source");
        assertTrue(session.untrusted().contains("sandbox:notes.md"));
    }
}
