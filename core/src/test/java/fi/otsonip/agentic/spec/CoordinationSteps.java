package fi.otsonip.agentic.spec;

import fi.otsonip.agentic.core.coord.Claim;
import fi.otsonip.agentic.core.coord.ClaimRegistry;
import fi.otsonip.agentic.core.coord.WorkflowEngine;
import fi.otsonip.agentic.core.coord.WorkflowEngine.Step;
import fi.otsonip.agentic.core.coord.WorkflowEngine.Workflow;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CoordinationSteps {

    private final long[] now = {1_000};
    private final ClaimRegistry claims = new ClaimRegistry(() -> now[0]);

    private Claim a1Claim;
    private Claim a2Claim;
    private RuntimeException failure;
    private String lastArea;

    private WorkflowEngine workflow;

    // ---------------------------------------------------------------- leases

    private void acquire(String owner, String area, long ttlMillis) {
        lastArea = area;
        try {
            Claim c = claims.acquire(area, owner, Claim.Mode.EXCLUSIVE, ttlMillis);
            failure = null;
            if (owner.equals("a1")) {
                a1Claim = c;
            } else {
                a2Claim = c;
            }
        } catch (RuntimeException e) {
            failure = e;
        }
    }

    @Given("agent {word} holds an exclusive lease on {string}")
    public void exclusive(String owner, String area) {
        acquire(owner, area, 60_000);
        assertTrue(failure == null, "setup failed: " + (failure == null ? "" : failure.getMessage()));
    }

    @Given("agent {word} holds an exclusive lease on {string} for {int} seconds")
    public void exclusiveFor(String owner, String area, int seconds) {
        acquire(owner, area, seconds * 1000L);
        assertTrue(failure == null, "setup failed");
    }

    @Given("agent {word} holds a shared lease on {string}")
    public void shared(String owner, String area) {
        lastArea = area;
        Claim c = claims.acquire(area, owner, Claim.Mode.SHARED, 60_000);
        if (owner.equals("a1")) {
            a1Claim = c;
        } else {
            a2Claim = c;
        }
    }

    @When("agent {word} asks for an exclusive lease on {string}")
    public void askExclusive(String owner, String area) {
        acquire(owner, area, 60_000);
    }

    @When("agent {word} asks for a shared lease on {string}")
    public void askShared(String owner, String area) {
        lastArea = area;
        try {
            claims.acquire(area, owner, Claim.Mode.SHARED, 60_000);
            failure = null;
        } catch (RuntimeException e) {
            failure = e;
        }
    }

    @When("agent {word} takes the area")
    public void takesArea(String owner) {
        a2Claim = claims.acquire(lastArea, owner, Claim.Mode.EXCLUSIVE, 60_000);
    }

    @When("agent {word} renews the lease")
    public void renew(String owner) {
        claims.acquire(lastArea, owner, Claim.Mode.EXCLUSIVE, 60_000);
    }

    @When("time moves forward {int} seconds")
    public void advance(int seconds) {
        now[0] += seconds * 1000L;
    }

    @Then("the request is refused and the error names {string}")
    public void refusedNaming(String name) {
        assertTrue(failure != null, "expected a conflict, none was raised");
        assertTrue(failure.getMessage().contains(name),
                "expected the error to name '" + name + "', got: " + failure.getMessage());
    }

    @Then("the request is refused")
    public void refused() {
        assertTrue(failure != null, "expected a conflict, none was raised");
    }

    @Then("the request succeeds")
    public void succeeds() {
        assertTrue(failure == null, "expected success, got: " + (failure == null ? "" : failure.getMessage()));
    }

    @Then("the request succeeds with a higher fence")
    public void succeedsHigherFence() {
        assertTrue(failure == null, "expected success");
        assertTrue(a2Claim.fence() > a1Claim.fence(), "fence did not advance");
    }

    @Then("agent {word} is no longer allowed to write")
    public void cannotWrite(String owner) {
        Claim claim = owner.equals("a1") ? a1Claim : a2Claim;
        assertFalse(claims.permits(lastArea, owner, claim.fence()),
                owner + " must not be able to write with a stale fence");
    }

    @Then("the fence is unchanged")
    public void fenceUnchanged() {
        Claim current = claims.holder(lastArea).orElseThrow();
        assertEquals(a1Claim.fence(), current.fence());
    }

    // ---------------------------------------------------------------- workflow

    @Given("a workflow plan then api then review")
    public void workflowLinear() {
        workflow = new WorkflowEngine(new Workflow("wf", "linear", List.of(
                new Step("plan", "Plan", "architect", List.of(), false),
                new Step("api", "API", "coder", List.of("plan"), false),
                new Step("review", "Review", "reviewer", List.of("api"), false))));
    }

    @Given("a workflow plan, api and a gated review")
    public void workflowGated() {
        workflow = new WorkflowEngine(new Workflow("wf", "gated", List.of(
                new Step("plan", "Plan", "architect", List.of(), false),
                new Step("api", "API", "coder", List.of("plan"), false),
                new Step("review", "Review", "reviewer", List.of("api"), true),
                new Step("ship", "Ship", "ops", List.of("review"), false))));
    }

    @When("the api step is started")
    public void startApi() {
        try {
            workflow.begin("api", "coder");
            failure = null;
        } catch (RuntimeException e) {
            failure = e;
        }
    }

    @When("plan and api are completed")
    public void completePlanAndApi() {
        workflow.begin("plan", "architect");
        workflow.complete("plan", "architect");
        workflow.begin("api", "coder");
        workflow.complete("api", "coder");
    }

    @Then("the workflow refuses because {string} is not done")
    public void refusesBecause(String step) {
        assertTrue(failure != null, "expected the workflow to refuse");
        assertTrue(failure.getMessage().contains(step),
                "expected the message to name '" + step + "', got: " + failure.getMessage());
    }

    @Then("review is ready")
    public void reviewReady() {
        assertTrue(workflow.ready().contains("review"), "ready was " + workflow.ready());
    }

    @Then("after review is completed it waits for approval")
    public void waitsForApproval() {
        workflow.begin("review", "reviewer");
        workflow.complete("review", "reviewer");
        assertEquals(WorkflowEngine.State.AWAITING_APPROVAL,
                workflow.status().stream().filter(s -> s.id().equals("review")).findFirst().orElseThrow().state());
    }

    @Then("ship is not ready before the approval")
    public void shipBlocked() {
        assertFalse(workflow.ready().contains("ship"), "ship must not be ready before approval");
        workflow.approve("review");
        assertTrue(workflow.ready().contains("ship"), "ship should open after approval");
    }

    @Then("a second exclusive acquire on the same area throws")
    public void secondAcquireThrows() {
        assertThrows(ClaimRegistry.ClaimConflictException.class,
                () -> claims.acquire("file:z", "a2", Claim.Mode.EXCLUSIVE, 1000));
    }
}
