package fi.otsonip.agentic.core.policy;

import fi.otsonip.agentic.core.policy.AutonomyPolicy.Action;
import fi.otsonip.agentic.core.policy.AutonomyPolicy.Verdict;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AT2: the boundary is the product. Every test here is about a refusal being the default rather than
 * something a role has to earn back.
 */
class AutonomyPolicyTest {

    @TempDir
    Path dir;

    private AutonomyPolicy policy() {
        return new AutonomyPolicy(List.of(
                new AutonomyPolicy.Rule("coder", List.of("code", "tests"), 2, false),
                new AutonomyPolicy.Rule("architect", List.of("spec"), 3, true),
                new AutonomyPolicy.Rule("sysadmin", List.of("*"), 1, false)));
    }

    @Test
    void aRoleWithNoRuleHasNoAuthority() {
        var decision = policy().decide("intern", "code", Action.ACT, 0);

        assertEquals(Verdict.DENY, decision.verdict());
        assertTrue(decision.reason().contains("no autonomy rule"), decision.reason());
    }

    @Test
    void aRoleMayActInsideItsOwnAreaOnly() {
        assertEquals(Verdict.ALLOW, policy().decide("coder", "code", Action.ACT, 1).verdict());
        assertEquals(Verdict.DENY, policy().decide("coder", "deploy", Action.ACT, 1).verdict());
    }

    @Test
    void riskAboveTheLimitEscalatesInsteadOfRunning() {
        var decision = policy().decide("coder", "code", Action.ACT, 3);

        assertEquals(Verdict.ESCALATE, decision.verdict());
        assertTrue(decision.reason().contains("risk 3 is above the limit 2"), decision.reason());
    }

    @Test
    void actingInAnAreaDoesNotImplyApprovingGates() {
        var decision = policy().decide("coder", "code", Action.APPROVE_GATE, 0);

        assertEquals(Verdict.ESCALATE, decision.verdict());
        assertTrue(decision.reason().contains("may not sign off on gates"), decision.reason());
        assertEquals(Verdict.ALLOW, policy().decide("architect", "spec", Action.APPROVE_GATE, 0).verdict(),
                "but the role the rule names does approve its own gates");
    }

    @Test
    void theWildcardAreaIsAnExplicitChoice() {
        assertEquals(Verdict.ALLOW, policy().decide("sysadmin", "anything", Action.ACT, 0).verdict());
        assertEquals(Verdict.ESCALATE, policy().decide("sysadmin", "anything", Action.ACT, 2).verdict(),
                "a wildcard area is still bounded by risk");
    }

    @Test
    void aMissingFileMeansNoExtraRightsAtAll() {
        AutonomyPolicy loaded = AutonomyPolicy.load(dir.resolve("ei-ole.json"));

        assertEquals(List.of(), loaded.rules());
        assertEquals(Verdict.DENY, loaded.decide("coder", "code", Action.ACT, 0).verdict());
    }

    @Test
    void thePolicyIsAFileAHumanCanReadAndEdit() throws Exception {
        AutonomyPolicy policy = policy();
        policy.save(dir.resolve("autonomy.json"));

        String json = Files.readString(dir.resolve("autonomy.json"));
        assertTrue(json.contains("\"mayApproveGates\""), json);

        AutonomyPolicy reloaded = AutonomyPolicy.load(dir.resolve("autonomy.json"));
        assertEquals(3, reloaded.rules().size());
        assertEquals(Verdict.ALLOW, reloaded.decide("architect", "spec", Action.APPROVE_GATE, 1).verdict(),
                "a rule survives the round trip with its permission intact");
        assertEquals(Verdict.ESCALATE, reloaded.decide("coder", "code", Action.APPROVE_GATE, 0).verdict());
    }

    @Test
    void aBrokenFileFailsClosed() throws Exception {
        Files.writeString(dir.resolve("autonomy.json"), "{ this is not json");

        AutonomyPolicy loaded = AutonomyPolicy.load(dir.resolve("autonomy.json"));

        assertEquals(Verdict.DENY, loaded.decide("coder", "code", Action.ACT, 0).verdict(),
                "an unreadable policy grants nothing, rather than everything");
    }
}
