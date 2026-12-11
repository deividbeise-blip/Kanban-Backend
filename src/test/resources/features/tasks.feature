Feature: Tasks on the team board
  Any member of a team can create, edit, move and delete the team's tasks.
  People outside the team cannot touch them.

  Background:
    Given the following users have registered and logged in:
      | Alice |
      | Bob   |
      | Carol |
    And Alice has created the team "Apollo"
    And Bob has joined the team "Apollo"
    And Alice has created the task "Write the docs" on the team "Apollo" assigned to Alice

  Scenario: A member creates a task
    When Bob creates the task "Fix the login bug" on the team "Apollo" assigned to Bob
    Then the request succeeds
    And the board of the team "Apollo" shows the task "Fix the login bug" in "To do" assigned to Bob

  Scenario: A member edits a task created by someone else
    When Bob renames the task "Write the docs" to "Write the user guide"
    Then the request succeeds
    And the board of the team "Apollo" shows the task "Write the user guide" in "To do" assigned to Alice

  Scenario: A member moves a task to another column
    When Bob moves the task "Write the docs" to "Doing"
    Then the request succeeds
    And the board of the team "Apollo" shows the task "Write the docs" in "Doing" assigned to Alice

  Scenario: A member deletes a task
    When Bob deletes the task "Write the docs"
    Then the request succeeds
    And the board of the team "Apollo" has no task "Write the docs"

  Scenario Outline: A user who is not a member cannot work with the team's tasks
    When Carol tries to <action>
    Then the request is rejected as forbidden
    And the board of the team "Apollo" shows the task "Write the docs" in "To do" assigned to Alice

    Examples:
      | action                                     |
      | create a task on the team "Apollo"         |
      | edit the task "Write the docs"             |
      | move the task "Write the docs" to "Doing"  |
      | delete the task "Write the docs"           |
      | view the board of the team "Apollo"        |
