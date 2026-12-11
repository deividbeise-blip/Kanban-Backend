Feature: Sign in with Google
  Google already checks who the user is, so signing in with Google skips the email code.
  A Google account with an unknown email creates a new user without a password.

  Scenario: A new user signs in with Google without a verification code
    Given Dana has a Google account
    When Dana signs in with Google
    Then Dana is signed in without a verification code
    And no email was sent to Dana

  Scenario: An existing user signs in with a Google account that has the same email
    Given Erin has registered with the password "Secret123!"
    And Erin has a Google account
    When Erin signs in with Google
    Then Erin is signed in without a verification code
    And Erin is signed in to the account created at registration

  Scenario: An invalid Google token is rejected
    Given Google rejects the token "forged-google-token"
    When someone signs in with the Google token "forged-google-token"
    Then the request is rejected as unauthorized
    And no access token is returned

  Scenario: A user created through Google cannot log in with a password
    Given Dana has signed in with Google for the first time
    When Dana logs in with the password "AnyPassword1!"
    Then the request is rejected as unauthorized
    And no access token is returned
