Feature: Password reset
  A user who forgot the password asks for a reset link by email and chooses a new password.

  Background:
    Given Alice has registered with the password "Secret123!"

  Scenario: A user resets the password with the link sent by email
    When Alice asks for a password reset
    Then the request succeeds
    And Alice receives a password reset link by email
    When Alice sets the new password "NewSecret456!" using the link from the email
    Then the request succeeds
    And Alice can log in with the password "NewSecret456!"
    And Alice cannot log in with the password "Secret123!"

  Scenario: A reset link works only once
    Given Alice has reset the password to "NewSecret456!" using the link from the email
    When Alice sets the new password "Another789!" using the link from the email
    Then the request is rejected as unauthorized
    And Alice can log in with the password "NewSecret456!"
