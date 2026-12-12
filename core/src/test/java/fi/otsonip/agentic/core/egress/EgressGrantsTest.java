package fi.otsonip.agentic.core.egress;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A grant is an exception with an end. The tests that matter: it can be added, it expires on its own,
 * it never widens the scope it was written for, and a broken file opens nothing.
 */
class EgressGrantsTest {

    @Test
    void aGrantBecomesARuleAndSurvivesAReread(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("egress-grants.json");
        EgressGrants grants = new EgressGrants(file);
        grants.add("repo.maven.apache.org", 443, "sbx-042", Duration.ofMinutes(15), "juho", "a build");

        List<EgressPolicy.Rule> rules = grants.activeRules();
        assertEquals(1, rules.size());
        assertEquals("repo.maven.apache.org", rules.get(0).host());
        assertEquals(443, rules.get(0).port());
        assertEquals("sandbox", rules.get(0).scope());

        // A second reader (the gateway) sees the same grant without a restart.
        EgressGrants other = new EgressGrants(file);
        assertEquals(1, other.activeRules().size());
        assertTrue(other.activeRules().get(0).host().equals("repo.maven.apache.org"));
    }

    @Test
    void anExpiredGrantIsNotInForce(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("egress-grants.json");
        Files.writeString(file, """
                { "grants": [
                  { "host": "old.example", "port": 443, "sandbox": "sbx-1",
                    "grantedBy": "juho", "expiresAt": "2020-01-01T00:00:00Z", "reason": "long gone" }
                ] }""");
        assertTrue(new EgressGrants(file).activeRules().isEmpty());
    }

    @Test
    void aGrantWithoutAnExpiryIsNotAGrant(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("egress-grants.json");
        Files.writeString(file, """
                { "grants": [ { "host": "no-end.example", "port": 443, "sandbox": "sbx-1" } ] }""");
        assertTrue(new EgressGrants(file).activeRules().isEmpty(),
                "an approval that never expires is a configuration change, not an approval");
    }

    @Test
    void aBrokenFileOpensNothingAndKeepsTheLastKnownSet(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("egress-grants.json");
        EgressGrants grants = new EgressGrants(file);
        grants.add("a.example", 443, "sbx-1", Duration.ofMinutes(5), "juho", "x");
        assertEquals(1, grants.activeRules().size());

        Files.writeString(file, "{ this is not json");
        Thread.sleep(20);            // mtime granularity on some filesystems is 10 ms
        assertEquals(1, grants.activeRules().size(), "the last good set stays; nothing is widened");
    }

    @Test
    void aGrantCanBeRevokedBeforeItsWindowEnds(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("egress-grants.json");
        EgressGrants grants = new EgressGrants(file);
        grants.add("pypi.org", 443, "sbx-1", Duration.ofMinutes(15), "juho", "x");
        grants.add("npmjs.org", 443, "sbx-1", Duration.ofMinutes(15), "juho", "y");

        assertEquals(1, grants.remove("pypi.org", 443));
        assertEquals(List.of("npmjs.org"), grants.activeRules().stream()
                .map(EgressPolicy.Rule::host).toList());
        assertEquals(1, new EgressGrants(file).activeRules().size(), "the removal is on disk");
        assertEquals(0, grants.remove("nothing.example", 443));
    }

    @Test
    void aGrantDoesNotBecomeABrokerPermission(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("egress-grants.json");
        new EgressGrants(file).add("pypi.org", 443, "sbx-1", Duration.ofMinutes(5), "juho", "x");
        EgressPolicy policy = EgressPolicy.of(new EgressGrants(file).activeRules());
        assertTrue(policy.decide("pypi.org", 443).allowed());
        assertFalse(policy.broker().decide("pypi.org", 443).allowed(),
                "a sandbox grant must not open an integration tool's door");
    }
}
