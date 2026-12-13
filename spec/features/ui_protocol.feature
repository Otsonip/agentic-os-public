Feature: Generative UI protocol
  The agent describes a screen as a validated surface, never as markup.
  Every rule here is enforced by ComponentRegistry + UiValidator before anything is rendered.

  Scenario: A well-formed surface is accepted
    Given the component library is available
    When the agent renders a card with a text child
    Then the surface is valid

  Scenario: An unknown component type is refused
    Given the component library is available
    When the agent renders a component of type "Script"
    Then the surface is invalid and the error mentions "unknown type"

  Scenario: A dangling child is refused
    When the agent renders a card whose child does not exist
    Then the surface is invalid and the error mentions "missing child"

  Scenario: A cycle is refused
    When two cards are each other's child
    Then the surface is invalid and the error mentions "cycle"

  Scenario: Props are checked against the component schema
    When the agent renders a slider without bounds
    Then the surface is invalid

  Scenario: A leaf cannot have children
    When the agent renders a text with a child
    Then the surface is invalid and the error mentions "does not accept children"

  Scenario: Patching never mutates the original surface
    Given a surface with one text component
    When the agent patches the text value to "after"
    Then the original surface still holds "before"
    And the patched surface holds "after"
