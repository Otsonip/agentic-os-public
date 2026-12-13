Feature: Sandboxed workspace
  The agent may read and write only under one directory. This is a correctness
  boundary, not a security boundary against hostile local code; the container
  replaces it later behind the same interface.

  Scenario: Writes and reads stay inside the workspace
    Given a workspace directory
    When the agent writes "docs/a.md" with "hello"
    Then reading "docs/a.md" returns "hello"

  Scenario: Path traversal is refused
    When the agent writes "../escape.txt" with "x"
    Then the sandbox refuses the path

  Scenario: Absolute paths are refused
    When the agent writes "C:/Windows/evil.txt" with "x"
    Then the sandbox refuses the path

  Scenario: Denied directories are refused
    When the agent writes ".git/config" with "x"
    Then the sandbox refuses the path

  Scenario: Oversized content is refused
    When the agent writes 5 megabytes into "big.txt"
    Then the sandbox refuses the content
