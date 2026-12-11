Feature: Teams and invitations
  Whoever creates a team becomes its master. The master invites people by email,
  and an invited user becomes a member only after accepting the invitation.

  Background:
    Given the following users have registered and logged in:
      | Alice |
      | Bob   |
      | Carol |

  Scenario: A user creates a team and becomes its master
    When Alice creates the team "Apollo"
    Then the request succeeds
    And Alice is the master of the team "Apollo"
    And the team "Apollo" appears in the teams of Alice

  Scenario: An invited user accepts the invitation and becomes a member
    Given Alice has created the team "Apollo"
    When Alice invites Bob to the team "Apollo" by email
    Then the request succeeds
    And Bob has a pending invitation to the team "Apollo" from Alice
    When Bob accepts the invitation to the team "Apollo"
    Then the request succeeds
    And the team "Apollo" appears in the teams of Bob
    And the members of the team "Apollo" are:
      | Alice |
      | Bob   |
    And Bob has no pending invitations

  Scenario: An invited user declines the invitation
    Given Alice has created the team "Apollo"
    And Alice has invited Bob to the team "Apollo"
    When Bob declines the invitation to the team "Apollo"
    Then the request succeeds
    And Bob has no pending invitations
    And the team "Apollo" does not appear in the teams of Bob
    And the team "Apollo" has no pending invitations
    And the members of the team "Apollo" are:
      | Alice |

  Scenario: A user who is not a member cannot see the team
    Given Alice has created the team "Apollo"
    And Bob has joined the team "Apollo"
    Then the team "Apollo" does not appear in the teams of Carol
    When Carol asks for the members of the team "Apollo"
    Then the request is rejected as forbidden
    When Carol tries to view the board of the team "Apollo"
    Then the request is rejected as forbidden
