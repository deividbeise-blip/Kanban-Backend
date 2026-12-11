Feature: Team membership rules
  When someone stops being a member, their tasks stay on the board without an assignee.
  The master must hand over the master role before leaving.
  Deleting a team removes its tasks and its chat.

  Background:
    Given the following users have registered and logged in:
      | Alice |
      | Bob   |
    And Alice has created the team "Apollo"
    And Bob has joined the team "Apollo"
    And Alice has created the task "Prepare the demo" on the team "Apollo" assigned to Bob

  Scenario: The tasks of a member who leaves the team become unassigned
    When Bob leaves the team "Apollo"
    Then the request succeeds
    And Bob is no longer a member of the team "Apollo"
    And the board of the team "Apollo" shows the task "Prepare the demo" without an assignee

  Scenario: The tasks of a member removed by the master become unassigned
    When Alice removes Bob from the team "Apollo"
    Then the request succeeds
    And Bob is no longer a member of the team "Apollo"
    And the board of the team "Apollo" shows the task "Prepare the demo" without an assignee

  Scenario: The master cannot leave without handing over the master role
    When Alice leaves the team "Apollo"
    Then the request is rejected as a conflict
    And Alice is still the master of the team "Apollo"
    When Alice makes Bob the master of the team "Apollo"
    Then the request succeeds
    When Alice leaves the team "Apollo"
    Then the request succeeds
    And Bob is the master of the team "Apollo"
    And Alice is no longer a member of the team "Apollo"

  Scenario: Deleting a team deletes its tasks and chat messages
    Given Bob has sent the chat message "See you at the demo" to the team "Apollo"
    When Alice deletes the team "Apollo"
    Then the request succeeds
    And the team "Apollo" does not appear in the teams of Alice
    And the team "Apollo" does not appear in the teams of Bob
    And the task "Prepare the demo" no longer exists
    And no chat messages of the team "Apollo" are left
