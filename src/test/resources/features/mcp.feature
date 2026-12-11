Feature: Operating the board from an AI assistant (MCP)
  A user creates a personal access token in the app and gives it to their AI assistant.
  The assistant then works on the user's boards through the MCP endpoint, as that user,
  with the same rules as the web app.

  Background:
    Given the following users have registered and logged in:
      | Alice |
      | Bob   |
      | Carol |
    And Alice has created the team "Apollo"
    And Bob has joined the team "Apollo"

  Scenario: A user creates a token and operates the board through the MCP endpoint
    Given Bob is watching the board of the team "Apollo"
    When Alice creates a personal access token named "Claude Code"
    Then the request succeeds
    And the personal access token of Alice is shown only when it is created
    When Alice's assistant creates the task "Plan the release" on the team "Apollo" through MCP
    Then the MCP tool call succeeds
    And Bob receives a "TASK_CREATED" event for the task "Plan the release" in "To do" made by Alice
    When Alice's assistant moves the task "Plan the release" to "Doing" through MCP
    Then the MCP tool call succeeds
    When Alice's assistant assigns the task "Plan the release" to Bob through MCP
    Then the MCP tool call succeeds
    And the board of the team "Apollo" shows the task "Plan the release" in "Doing" assigned to Bob

  Scenario: A revoked token can no longer use the MCP endpoint
    Given Alice has created a personal access token named "Old laptop"
    And Alice's assistant lists the teams through MCP
    And the MCP tool call succeeds
    When Alice revokes the personal access token "Old laptop"
    Then the request succeeds
    When Alice's assistant lists the teams through MCP
    Then the MCP endpoint rejects the request as unauthorized

  Scenario: The assistant of a user who is not a member cannot touch the team's board
    Given Carol has created a personal access token named "Claude Desktop"
    When Carol's assistant asks for the board of the team "Apollo" through MCP
    Then the MCP tool call fails with the message "You are not a member of this team."

  Scenario: The assistant must confirm before deleting a task
    Given Alice has created the task "Write the docs" on the team "Apollo" assigned to Alice
    And Alice has created a personal access token named "Claude Code"
    When Alice's assistant deletes the task "Write the docs" through MCP without confirming
    Then the MCP tool call fails with a message containing "confirm=true"
    And the board of the team "Apollo" shows the task "Write the docs" in "To do" assigned to Alice
