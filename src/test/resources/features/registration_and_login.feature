Feature: Registration and login
  To keep accounts safe, a user confirms the first login with a 6-digit code sent by email.
  After logging in, the user gets an access token and a refresh token to renew it.

  Scenario: A new user registers and logs in with the code sent by email
    Given Alice has registered with the password "Secret123!"
    When Alice logs in with the password "Secret123!"
    Then Alice is asked for a verification code
    And Alice has received a verification code by email
    When Alice confirms the login with the code from the email
    Then Alice is logged in

  Scenario: A wrong verification code is rejected
    Given Alice has registered with the password "Secret123!"
    And Alice has entered the password "Secret123!" and was asked for a verification code
    When Alice confirms the login with a wrong code
    Then the request is rejected as unauthorized
    And Alice is not logged in
    When Alice confirms the login with the code from the email
    Then Alice is logged in

  Scenario: The refresh token gives a new access token
    Given Alice is a registered user who has logged in
    When Alice renews the session with the refresh token
    Then Alice receives a new access token
    And the new access token of Alice opens the profile of Alice
