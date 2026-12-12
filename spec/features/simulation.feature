Feature: Deterministic process simulation
  The numbers on screen come from the simulator, never from the model.
  Given the same graph, overrides and seed, the result is bit-identical on every run.

  Scenario: A fixed chain sums exactly
    Given a chain of 2, 3 and 4 days
    When the simulation runs with seed 42
    Then the median duration is 9
    And the critical path is "a, b, c"

  Scenario: Parallel work takes the longest path
    Given a chain of 2, 3 and 4 days with a parallel branch of 5 days
    When the simulation runs with seed 7
    Then the median duration is 9

  Scenario: The same seed repeats exactly
    Given a stochastic three-node graph
    When the simulation runs twice with seed 7
    Then both runs report the same median

  Scenario: A different seed moves the estimate but not the model
    Given a stochastic three-node graph
    When the simulation runs with seed 1 and seed 2
    Then the medians differ
    And the medians are within 15 percent of each other

  Scenario: A resource-sensitive node reacts to its parameter
    Given a node of 10 days that shrinks 25 percent per resource unit with 2 resources
    When resources change to 4
    Then the median duration is 5

  Scenario: Parameter factors cannot go negative
    Given a node of 10 days that shrinks 25 percent per resource unit with 2 resources
    When resources change to 100
    Then the median duration is greater than 0

  Scenario: Quantiles are ordered
    Given a stochastic three-node graph
    When the simulation runs with seed 99
    Then the p10 is at most the median
    And the median is at most the p90

  Scenario: An invalid graph is rejected before it is simulated
    Given a graph with a cycle
    When the simulation is attempted
    Then it fails with a validation error
