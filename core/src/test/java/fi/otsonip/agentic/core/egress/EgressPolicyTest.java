package fi.otsonip.agentic.core.egress;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every test here is a destination that must not be reachable, or the one that must be. The policy is
 * the only thing standing between "the model picked a name" and "a socket opened", so its refusals are
 * the feature.
 */
class EgressPolicyTest {

    private static EgressPolicy github() {
        return EgressPolicy.of(List.of(new EgressPolicy.Rule("github", "api.github.com", 443, "the API")));
    }

    @Test
    void theDeclaredHostAndPortAreAllowed() {
        EgressPolicy.Decision d = github().decide("api.github.com", 443);
        assertTrue(d.allowed());
        assertEquals("github", d.rule());
        assertEquals("api.github.com", d.host());
    }

    @Test
    void noRulesMeansNoTraffic() {
        EgressPolicy empty = EgressPolicy.of(List.of());
        assertFalse(empty.decide("api.github.com", 443).allowed());
        assertEquals("no destinations allowed", empty.describe());
    }

    @Test
    void aLookalikeSuffixIsNotTheHost() {
        // The classic: the real host as a prefix, someone else's domain after it.
        assertFalse(github().decide("api.github.com.evil.com", 443).allowed());
        assertFalse(github().decide("evil-api.github.com", 443).allowed());
        assertFalse(github().decide("github.com", 443).allowed());
    }

    @Test
    void caseAndOneTrailingDotAreTheSameMachine() {
        assertTrue(github().decide("API.GitHub.com", 443).allowed());
        assertTrue(github().decide("api.github.com.", 443).allowed());
    }

    @Test
    void thePortIsPartOfTheDestination() {
        assertFalse(github().decide("api.github.com", 80).allowed());
        assertFalse(github().decide("api.github.com", 8443).allowed());
        assertFalse(github().decide("api.github.com", 0).allowed());
    }

    @Test
    void aSchemeOrPathNeverCountsAsAHost() {
        // A caller that pastes a URL into the host field must be refused, not "repaired" to look valid.
        assertFalse(github().decide("https://api.github.com", 443).allowed());
        assertFalse(github().decide("api.github.com/repos", 443).allowed());
        assertFalse(github().decide("user@api.github.com", 443).allowed());
        assertFalse(github().decide("api.github.com?x=1", 443).allowed());
    }

    @Test
    void controlCharactersAreNotAHost() {
        // Header injection shape: the bytes that would split a request line or a Host header.
        assertFalse(github().decide("api.github.com\r\nHost: evil", 443).allowed());
        assertFalse(github().decide("api.github.com\n", 443).allowed());
        assertFalse(github().decide("api.github.com\t", 443).allowed());
        // Spaces around a host are trimmed; a space inside one is a different name and is denied.
        assertTrue(github().decide(" api.github.com ", 443).allowed());
        assertFalse(github().decide("api .github.com", 443).allowed());
    }

    @Test
    void anEmptyOrNullHostIsDenied() {
        assertFalse(github().decide("", 443).allowed());
        assertFalse(github().decide(null, 443).allowed());
        assertFalse(github().decide("   ", 443).allowed());
    }

    @Test
    void aWildcardRuleIsRefusedAtLoadTime() {
        // The dangerous shape is not a bad request but a policy that looks like it allows one host and
        // allows all of them. Refusing to load is the only answer that cannot be forgotten later.
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new EgressPolicy.Rule("github", "*.github.com", 443, ""));
        assertTrue(e.getMessage().contains("wildcards are not supported"), e.getMessage());
    }

    @Test
    void aRuleWithoutAHostOrWithAnImpossiblePortIsRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> new EgressPolicy.Rule("github", "", 443, ""));
        assertThrows(IllegalArgumentException.class,
                () -> new EgressPolicy.Rule("github", "api.github.com", 0, ""));
        assertThrows(IllegalArgumentException.class,
                () -> new EgressPolicy.Rule("github", "api.github.com", 70000, ""));
    }

    @Test
    void anIpv6LiteralMatchesItsBracketedForm() {
        EgressPolicy policy = EgressPolicy.of(List.of(
                new EgressPolicy.Rule("local", "::1", 8099, "the app itself")));
        assertTrue(policy.decide("[::1]", 8099).allowed());
        assertTrue(policy.decide("::1", 8099).allowed());
        assertFalse(policy.decide("[::1]", 8080).allowed());
    }

    @Test
    void aCyrillicHomoglyphIsNotTheAsciiHost() {
        // "\u0430pi" begins with a Cyrillic a: it renders identically and is a different domain.
        String lookalike = "\u0430pi.github.com";
        EgressPolicy.Decision d = github().decide(lookalike, 443);
        assertFalse(d.allowed());
        assertTrue(d.host().startsWith("xn--"), "a non-ASCII host is converted, not trusted: " + d.host());
    }

    @Test
    void aScopeDecidesWhichEnforcerSeesTheRule() {
        EgressPolicy all = EgressPolicy.of(List.of(
                new EgressPolicy.Rule("github", "api.github.com", 443, "", "broker"),
                new EgressPolicy.Rule("pypi", "pypi.org", 443, "", "sandbox"),
                new EgressPolicy.Rule("both", "example.com", 443, "", "both")));

        EgressPolicy broker = all.broker();
        EgressPolicy sandbox = all.sandbox();

        assertEquals(2, broker.rules().size(), broker.describe());
        assertEquals(2, sandbox.rules().size(), sandbox.describe());
        assertTrue(broker.decide("api.github.com", 443).allowed());
        assertFalse(sandbox.decide("api.github.com", 443).allowed(),
                "a broker rule is not a sandbox permission");
        assertTrue(sandbox.decide("pypi.org", 443).allowed());
        assertFalse(broker.decide("pypi.org", 443).allowed());
        assertTrue(broker.decide("example.com", 443).allowed());
        assertTrue(sandbox.decide("example.com", 443).allowed());
    }

    @Test
    void aRuleWithoutAScopeIsBothAndAnUnknownScopeIsRefused() {
        assertEquals("both", new EgressPolicy.Rule("x", "a.example", 1, "").scope());
        assertThrows(IllegalArgumentException.class,
                () -> new EgressPolicy.Rule("x", "a.example", 443, "", "everything"));
    }

    @Test
    void theDecisionNamesTheRuleSoAnAuditLineCanSayWhy() {
        EgressPolicy.Decision denied = github().decide("evil.example", 443);
        assertFalse(denied.allowed());
        assertTrue(denied.reason().contains("not on the allowlist"), denied.reason());
        assertTrue(denied.reason().contains("api.github.com:443"), denied.reason());
        assertTrue(github().describe().contains("api.github.com:443"));
    }
}
