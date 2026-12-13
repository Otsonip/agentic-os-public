Feature: Conflict-free multi-agent writes
  Two agents must never believe they own the same area.
  The arbiter is ClaimRegistry; the fence makes stale holders harmless.

  @trace.id:coord.claim @trace.layer:gherkin @trace.step:p1 @trace.status:passed
  Scenario: A second agent cannot take an exclusive lease
    Given agent a1 holds an exclusive lease on "file:docs.md"
    When agent a2 asks for an exclusive lease on "file:docs.md"
    Then the request is refused and the error names "a1"

  Scenario: Shared leases coexist
    Given agent a1 holds a shared lease on "doc:readme"
    When agent a2 asks for a shared lease on "doc:readme"
    Then the request succeeds

  @trace.id:coord.fence @trace.layer:gherkin @trace.steps:p1,p3 @trace.status:passed
  Scenario: An exclusive lease blocks shared readers
    Given agent a1 holds an exclusive lease on "graph:g"
    When agent a2 asks for a shared lease on "graph:g"
    Then the request is refused

  Scenario: An expired lease frees the area
    Given agent a1 holds an exclusive lease on "file:x" for 5 seconds
    When time moves forward 6 seconds
    And agent a2 asks for an exclusive lease on "file:x"
    Then the request succeeds with a higher fence

  Scenario: A stale fence cannot write
    Given agent a1 holds an exclusive lease on "file:y" for 5 seconds
    When time moves forward 6 seconds
    And agent a2 takes the area
    Then agent a1 is no longer allowed to write

  Scenario: Renewal keeps the fence
    Given agent a1 holds an exclusive lease on "surface:s" for 10 seconds
    When agent a1 renews the lease
    Then the fence is unchanged

  Scenario: A workflow will not start a step before its dependencies
    Given a workflow plan then api then review
    When the api step is started
    Then the workflow refuses because "plan" is not done

  Scenario: An approval gate blocks the next step
    Given a workflow plan, api and a gated review
    When plan and api are completed
    Then review is ready
    And after review is completed it waits for approval
    And ship is not ready before the approval
