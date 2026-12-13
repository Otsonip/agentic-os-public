package fi.otsonip.agentic.core.policy;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The four cells this closes are the ones where the word "irreversible" was doing the work of a rule.
 *
 * <p>A property that is only written down is advisory: a caller who skips the gate can call the tool and nothing
 * objects. These tests hold the property where it is enforced — at the call.
 */
class IrreversibleTest {

    @Test
    void anIrreversibleToolIsRefusedByDefault() {
        for (String tool : Irreversible.TOOLS) {
            String refusal = Irreversible.refusal(tool, false);
            assertNotNull(refusal, tool + " must be refused when the installation has not enabled it");
            assertTrue(refusal.contains("irreversible"), refusal);
            assertTrue(refusal.contains("agentic.irreversible=allow"), "and it says how to allow it: " + refusal);
        }
    }

    @Test
    void aReversibleToolIsNotTouched() {
        assertNull(Irreversible.refusal("fs.read", false));
        assertNull(Irreversible.refusal("graph.write", false));
        assertNull(Irreversible.refusal("ui.render", false));
        assertNull(Irreversible.refusal(null, false));
    }

    @Test
    void anInstallationThatEnabledThemGetsThrough() {
        assertNull(Irreversible.refusal("sandbox.exec", true));
        assertNull(Irreversible.refusal("publish.release", true));
    }

    @Test
    void theListIsShortOnPurpose() {
        // A list that grows quietly is a list that stops meaning anything: every entry here is an act with no undo.
        assertTrue(Irreversible.TOOLS.size() <= 6, "irreversible tools: " + Irreversible.TOOLS);
        assertTrue(!Irreversible.TOOLS.contains("sandbox.exec"),
                "the sandbox is the contained place to run a command; it is not the irreversible one");
        assertTrue(!Irreversible.TOOLS.contains("host.fs.write"),
                "a workspace write is scoped and recoverable; calling it irreversible would make the list noise");
        assertTrue(Irreversible.TOOLS.contains("publish.release"), "a published release cannot be unpublished");
    }
}
