Feature: Real-time board
  Members with the board open see the changes made by other members right away,
  without reloading the page.

  Background:
    Given the following users have registered and logged in:
      | Alice |
      | Bob   |
    And Alice has created the team "Apollo"
    And Bob has joined the team "Apollo"
    And Alice has created the task "Design the logo" on the team "Apollo" assigned to Alice

  Scenario: A member sees a task moved by another member
    Given Bob is watching the board of the team "Apollo"
    When Alice moves the task "Design the logo" to "Doing"
    Then the request succeeds
    And Bob receives a "TASK_MOVED" event for the task "Design the logo" in "Doing" made by Alice
