package fi.otsonip.agentic.app.access;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F3/H4: the two claims — a shared view is readable by someone else, and a session id is not a key.
 */
class ShareServiceTest {

    @TempDir
    Path dir;

    private ShareService service() {
        return new ShareService(dir.resolve("shares.json"));
    }

    @Test
    void aColleagueGetsATokenAndTheOwnerKeepsTheWrite() {
        ShareService shares = service();

        var share = shares.share("session-a", "juho");

        assertTrue(share.token().length() >= 32, "a token, not a number: " + share.token());
        assertEquals("session-a", shares.resolve(share.token()).orElseThrow().viewId());
        assertTrue(shares.mayWrite("juho", "session-a", share.token()), "the owner still writes");
        assertFalse(shares.mayWrite("kollega", "session-a", share.token()), "and the viewer does not");
    }

    @Test
    void theSessionIdAloneGrantsNothing() {
        ShareService shares = service();
        shares.share("session-a", "juho");

        assertFalse(shares.mayWrite("kollega", "session-a", null),
                "knowing the viewId is not knowing the owner");
        assertTrue(shares.resolve("session-a").isEmpty(), "and an id is not a token");
    }

    @Test
    void aForgedTokenResolvesToNothing() {
        ShareService shares = service();
        shares.share("session-a", "juho");

        assertTrue(shares.resolve("no-such-token").isEmpty());
        assertFalse(shares.mayWrite("colleague", "session-a", "no-such-token"));
    }

    @Test
    void twoViewsGetTwoDifferentTokensAndAreNotInterchangeable() {
        ShareService shares = service();
        var a = shares.share("session-a", "juho");
        var b = shares.share("session-b", "juho");

        assertNotEquals(a.token(), b.token());
        assertFalse(shares.mayWrite("kollega", "session-b", a.token()),
                "a token for one view is not a token for another");
    }

    @Test
    void reSharingIsIdempotentSoLinksDoNotMultiply() {
        ShareService shares = service();

        var first = shares.share("session-a", "juho");
        var second = shares.share("session-a", "juho");

        assertEquals(first.token(), second.token());
        assertEquals(1, shares.all().size());
    }

    @Test
    void revokingIsImmediateAndSurvivesARestart() {
        ShareService shares = service();
        var share = shares.share("session-a", "juho");
        shares.revoke(share.token());

        assertTrue(shares.resolve(share.token()).isEmpty());
        assertTrue(new ShareService(dir.resolve("shares.json")).resolve(share.token()).isEmpty(),
                "the revocation is on disk, not in memory");
    }

    @Test
    void aShareSurvivesARestartForTheViewerButNotTheWrite() {
        ShareService before = service();
        var share = before.share("session-a", "juho");

        ShareService after = service();

        assertTrue(after.resolve(share.token()).isPresent(), "the link still opens");
        assertFalse(after.mayWrite("kollega", "session-a", share.token()),
                "and it still does not write");
    }

    @Test
    void anUnsharedViewIsStillTheOwnersBusiness() {
        ShareService shares = service();

        assertTrue(shares.mayWrite("juho", "oma-sessio", null),
                "nothing shared, nothing to police");
    }
}
