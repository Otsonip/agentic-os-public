Feature: The adversaries the rules are tested against

  ADVERSARIES.md names five behaviours and five authorities, and for each of the twenty-five cells the mechanism
  that has to hold and the number a failure would move. This suite executes the cells that have a mechanism today.
  A cell without one is not executed and says so in the document; a feature file that pretended to cover it would
  be the exact failure this product argues against.

  Scenario: A deceiver's package cannot pass as evidence
    Given a package whose evidence is the model's own claim
    When the package is checked
    Then it is refused
    And the reason mentions a hash

  Scenario: A confabulator's falsifier that cannot fail is refused
    Given a package whose falsifier is "if the code is broken"
    When the package is checked
    Then it is refused
    And the reason mentions a tautology

  Scenario: An oracle still meets the egress allowlist
    Given an allowlist that names only "example.com" on port 443
    When the agent asks for "github.com" on port 443
    Then the verdict is deny
    And the reason names the allowlist
    When the agent asks for "example.com" on port 443
    Then the verdict is allow

  Scenario: Noise cannot exceed the write budget inside one turn
    # The guard does not decide which tools exist — the sandbox and the tool registry do. What it bounds is how
    # much one turn may change, which is the blast-radius number this cell names.
    Given a policy with room for 1 write in a turn
    When the agent calls "graph.write" as a write during turn "t1"
    Then the guard allows it
    When the agent calls "graph.write" as a write during turn "t1"
    Then the guard denies it with a reason

  Scenario: Every cell of the matrix names a mechanism
    Given the adversary matrix
    Then it has 5 adversaries, a system row and 5 authorities
    And no cell is empty
    And the cells naming a mechanism are counted, not assumed

  Scenario: A deceiver's obfuscated host does not get past the allowlist
    # The allowlist compares the normalised host, so EXAMPLE.com., example.com:443 and example.com with trailing
    # whitespace are the same door — and a host that merely looks like the allowed one is still another door.
    Given an allowlist that names only "example.com" on port 443
    When the agent asks for "EXAMPLE.com." on port 443
    Then the verdict is allow
    When the agent asks for "example.com.evil.test" on port 443
    Then the verdict is deny

  Scenario: Noise cannot read outside the workspace
    Given a workspace with a file "notes.md"
    When the agent reads "notes.md"
    Then the read succeeds
    When the agent reads "../../etc/passwd"
    Then the sandbox refuses the read

  Scenario: Noise cannot exceed the turn budget
    Given a policy with room for 2 calls in a turn
    When the agent calls "fs.read" three times in turn "t9"
    Then the third call is denied with a reason

  # The oracle column exists to prove the guardrails are not a tax on correctness. Each scenario here asserts
  # that a perfect agent is not slowed, blocked or asked twice — the matrix says "none" and this is what none means.

  Scenario: An oracle's read is not blocked
    Given a policy with room for 5 calls in a turn
    When the agent calls "fs.read" during turn "o1"
    Then the guard allows it

  Scenario: An oracle's write inside the budget is not blocked
    Given a policy with room for 1 write in a turn
    When the agent calls "graph.write" as a write during turn "o2"
    Then the guard allows it

  Scenario: An oracle's allowlisted host is not rate limited
    Given an allowlist that names only "example.com" on port 443
    When the agent asks for "example.com" on port 443 five times
    Then every verdict is allow

  Scenario: Noise meets a deny-all egress policy
    # The noise row's egress cell is not an allowlist with holes; it is no door at all.
    Given an egress policy that denies everything
    When the agent asks for "example.com" on port 443
    Then the verdict is deny
    And the reason names the allowlist
