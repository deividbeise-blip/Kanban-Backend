Feature: Team chat
  Members of a team talk in the team chat. Messages are sent in real time over WebSocket
  and the history can be read at any time. People outside the team cannot read or write.

  Background:
    Given the following users have registered and logged in:
      | Alice |
      | Bob   |
      | Carol |
    And Alice has created the team "Apollo"
    And Bob has joined the team "Apollo"

  Scenario: Members send messages and read the chat history
    When Bob sends the chat message "Hello team" to the team "Apollo"
    And Alice sends the chat message "Hi Bob, welcome" to the team "Apollo"
    Then the chat history of the team "Apollo" seen by Alice is:
      | sender | message         |
      | Bob    | Hello team      |
      | Alice  | Hi Bob, welcome |
    And the chat history of the team "Apollo" seen by Bob is:
      | sender | message         |
      | Bob    | Hello team      |
      | Alice  | Hi Bob, welcome |

  Scenario: A user who is not a member cannot read the chat history
    Given Bob has sent the chat message "Team only" to the team "Apollo"
    When Carol asks for the chat history of the team "Apollo"
    Then the request is rejected as forbidden

  Scenario: A user who is not a member cannot send chat messages
    When Carol tries to send the chat message "Let me in" to the team "Apollo"
    Then the chat server refuses the message of Carol because Carol is not a member of the team
    And the chat history of the team "Apollo" seen by Alice is empty
