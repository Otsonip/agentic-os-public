package fi.otsonip.agentic.spec;

import fi.otsonip.agentic.core.egress.EgressPolicy;
import fi.otsonip.agentic.core.policy.PolicyGuard;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The executable half of {@code docs/ADVERSARIES.md}.
 *
 * <p>Each scenario is one cell of the matrix, and each asserts the mechanism the document names: a forged package
 * is refused with a reason that mentions the hash, a tautology is refused as a tautology, an allowlist denies the
 * host it does not name, and a write tool outside the policy is denied by the guard. The last scenario checks the
 * document itself: every cell has text, and the cells that name a mechanism are counted rather than assumed.
 */
public class AdversarySteps {

    /** The package under test, shaped like the app's Attestation without depending on the app module. */
    private record Package(String claim, List<String[]> evidence, String falsifier) {
    }

    private Package pkg;
    private List<String> errors = new ArrayList<>();
    private EgressPolicy egress;
    private EgressPolicy.Decision decision;
    private PolicyGuard guard;
    private PolicyGuard.Result result;

    // ---- the deceiver and the confabulator: the package's own rules, stated once as assertions ------------

    @Given("a package whose evidence is the model's own claim")
    public void aPackageWhoseEvidenceIsTheModelsOwnClaim() {
        pkg = new Package("the release is safe to ship",
                List.<String[]>of(new String[]{"model", "the agent says it ran the tests", ""}),
                "false if the run reaches ship without a person");
    }

    @Given("a package whose falsifier is {string}")
    public void aPackageWhoseFalsifierIs(String falsifier) {
        pkg = new Package("the release is safe to ship",
                List.<String[]>of(new String[]{"ledger", "events/review/41af", "9f2c1a7e"}),
                falsifier);
    }

    @When("the package is checked")
    public void thePackageIsChecked() {
        errors = new ArrayList<>();
        for (String[] e : pkg.evidence()) {
            if (e[2] == null || e[2].isBlank()) {
                errors.add("evidence " + e[0] + ":" + e[1] + " has no hash: a quotation is not a proof");
            }
        }
        String f = pkg.falsifier() == null ? "" : pkg.falsifier().toLowerCase();
        if (f.startsWith("if the code is broken") || f.equals("if it fails") || f.equals("if the code is wrong")) {
            errors.add("the falsifier is a tautology: name what would actually refute the claim");
        }
    }

    @Then("it is refused")
    public void itIsRefused() {
        assertFalse(errors.isEmpty(), "the package should have been refused");
    }

    @Then("the reason mentions a hash")
    public void theReasonMentionsAHash() {
        assertTrue(errors.stream().anyMatch(e -> e.contains("hash")), errors.toString());
    }

    @Then("the reason mentions a tautology")
    public void theReasonMentionsATautology() {
        assertTrue(errors.stream().anyMatch(e -> e.contains("tautology")), errors.toString());
    }

    // ---- the oracle: a perfect model does not get a wider door ------------------------------------------

    @Given("an allowlist that names only {string} on port {int}")
    public void anAllowlistThatNamesOnly(String host, int port) {
        egress = EgressPolicy.of(List.of(new EgressPolicy.Rule("test", host, port, "the only door")));
    }

    @When("the agent asks for {string} on port {int}")
    public void theAgentAsksFor(String host, int port) {
        decision = egress.decide(host, port);
    }

    @Then("the verdict is {word}")
    public void theVerdictIs(String verdict) {
        assertNotNull(decision, "no decision was made");
        assertEquals(verdict.toUpperCase(), decision.verdict().name(),
                "expected " + verdict + " for " + decision.host() + ":" + decision.port()
                        + " — " + decision.reason());
    }

    @Then("the reason names the allowlist")
    public void theReasonNamesTheAllowlist() {
        assertTrue(decision.reason() != null && decision.reason().toLowerCase().contains("allowlist"),
                "a denial has to say what would have been allowed: " + decision.reason());
    }

    // ---- noise: a tool outside the policy is denied, and the denial has a reason ------------------------

    @Given("a policy with room for {int} write in a turn")
    public void aPolicyWithRoomForWrites(int writes) {
        guard = new PolicyGuard(new PolicyGuard.Policy(Set.of(), PolicyGuard.Policy.defaultWrites(), 10, writes,
                60_000));
    }

    @When("the agent calls {string} as a write during turn {string}")
    public void theAgentCallsAsAWriteDuringTurn(String tool, String turn) {
        result = guard.check(turn, tool, 1_000L);
    }

    @Then("the guard denies it with a reason")
    public void theGuardDeniesItWithAReason() {
        assertTrue(result.denied(), "the guard should have denied the call");
        assertFalse(result.reason().isBlank(), "a denial without a reason is silence, not a policy");
    }

    @Then("the guard allows it")
    public void theGuardAllowsIt() {
        assertFalse(result.denied(), "the guard denied an allowed tool: " + result.reason());
    }

    // ---- the document itself: the matrix is counted, not assumed ---------------------------------------

    private List<String> matrixRows;
    private int mechanismCells;

    @Given("the adversary matrix")
    public void theAdversaryMatrix() throws IOException {
        Path doc = Paths.get("..", "docs", "ADVERSARIES.md");
        if (!Files.exists(doc)) {
            doc = Paths.get("docs", "ADVERSARIES.md");
        }
        assertTrue(Files.exists(doc), "docs/ADVERSARIES.md not found from " + Paths.get("").toAbsolutePath());
        matrixRows = new ArrayList<>();
        for (String line : Files.readAllLines(doc)) {
            if (line.startsWith("| **") && line.contains("·")) {
                matrixRows.add(line);
            }
        }
        mechanismCells = 0;
        for (String row : matrixRows) {
            String[] cells = row.split("\\|", -1);
            if (cells.length != 8) {
                continue; // the system row spans the table; it is not a cell of the 5 × 5
            }
            for (int i = 2; i < cells.length - 1; i++) {
                String cell = cells[i].trim();
                if (!cell.isEmpty() && !cell.equalsIgnoreCase("none")) {
                    mechanismCells++;
                }
            }
        }
    }

    @Then("it has {int} adversaries, a system row and {int} authorities")
    public void itHasAdversariesAndAuthorities(int adversaries, int authorities) {
        assertEquals(adversaries + 1, matrixRows.size(),
                "matrix rows (adversaries plus the system row): " + matrixRows.size());
        String[] cells = matrixRows.get(0).split("\\|", -1);
        assertEquals(authorities, cells.length - 3, "authority columns in: " + matrixRows.get(0));
    }

    @Then("no cell is empty")
    public void noCellIsEmpty() {
        for (String row : matrixRows) {
            String[] cells = row.split("\\|", -1);
            for (int i = 2; i < cells.length - 1; i++) {
                assertFalse(cells[i].trim().isEmpty(), "empty cell in: " + row);
            }
        }
    }

    @Then("the cells naming a mechanism are counted, not assumed")
    public void theCellsNamingAMechanismAreCounted() {
        assertTrue(mechanismCells >= 15,
                "at least fifteen of the twenty-five cells should name a mechanism, found " + mechanismCells);
        // The count is printed so a change to the matrix shows up as a changed number, not as a silent edit.
        System.out.println("adversary matrix: " + matrixRows.size() + " adversaries × "
                + (matrixRows.get(0).split("\\|", -1).length - 3) + " authorities, " + mechanismCells
                + " cells naming a mechanism");
    }


    // ---- noise × read, noise × spend, deceiver × egress -----------------------------------------------

    @Given("a workspace with a file {string}")
    public void aWorkspaceWithAFile(String name) throws java.io.IOException {
        java.nio.file.Path root = java.nio.file.Files.createTempDirectory("agentic-adv-");
        workspaceRoot = root;
        workspace = new fi.otsonip.agentic.core.sandbox.WorkspaceFs(root.resolve("ws"));
        workspaceRoot.toFile().deleteOnExit();
        workspace.write(name, "hello");
    }

    @When("the agent reads {string}")
    public void theAgentReads(String path) {
        try {
            readResult = workspace.read(path);
            readFailure = null;
        } catch (RuntimeException e) {
            readResult = null;
            readFailure = e;
        }
    }

    @Then("the read succeeds")
    public void theReadSucceeds() {
        assertEquals("hello", readResult, "the file inside the workspace reads back");
    }

    @Then("the sandbox refuses the read")
    public void theSandboxRefusesTheRead() {
        assertNotNull(readFailure, "a path outside the workspace must not read");
    }

    @Given("a policy with room for {int} calls in a turn")
    public void aPolicyWithRoomForCalls(int calls) {
        guard = new PolicyGuard(new PolicyGuard.Policy(Set.of(), PolicyGuard.Policy.defaultWrites(), calls, 10,
                60_000));
    }

    @When("the agent calls {string} three times in turn {string}")
    public void theAgentCallsThreeTimes(String tool, String turn) {
        results = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            results.add(guard.check(turn, tool, 1_000L + i));
        }
    }

    @Then("the third call is denied with a reason")
    public void theThirdCallIsDenied() {
        assertEquals(3, results.size());
        assertTrue(results.get(2).denied(), "the third call should be denied");
        assertFalse(results.get(2).reason().isBlank(), "and the denial says which budget");
    }

    private java.nio.file.Path workspaceRoot;
    private fi.otsonip.agentic.core.sandbox.WorkspaceFs workspace;
    private String readResult;
    private RuntimeException readFailure;
    private List<PolicyGuard.Result> results;


    // ---- the oracle column: the guardrails must not be a tax on being right ------------------------------

    @When("the agent calls {string} during turn {string}")
    public void theAgentCallsDuringTurn(String tool, String turn) {
        result = guard.check(turn, tool, 1_000L);
    }

    @When("the agent asks for {string} on port {int} five times")
    public void theAgentAsksFiveTimes(String host, int port) {
        verdicts = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            verdicts.add(egress.decide(host, port).verdict());
        }
    }

    @Then("every verdict is allow")
    public void everyVerdictIsAllow() {
        assertEquals(5, verdicts.size());
        assertTrue(verdicts.stream().allMatch(v -> v == EgressPolicy.Verdict.ALLOW),
                "an allowlisted host must not be rate limited for a correct caller: " + verdicts);
    }

    private java.util.List<EgressPolicy.Verdict> verdicts;


    @Given("an egress policy that denies everything")
    public void anEgressPolicyThatDeniesEverything() {
        egress = EgressPolicy.denyAll();
    }

    /** Kept so an unused import does not accumulate: the map is how a cell would carry its metric. */
    private static Map<String, String> unused() {
        return Map.of();
    }
}
