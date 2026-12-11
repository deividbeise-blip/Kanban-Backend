package br.com.devbeise.spring_boot_kanban.functional.steps;

import br.com.devbeise.spring_boot_kanban.functional.support.Accounts;
import br.com.devbeise.spring_boot_kanban.functional.support.ApiClient;
import br.com.devbeise.spring_boot_kanban.functional.support.ApiResponse;
import br.com.devbeise.spring_boot_kanban.functional.support.CapturingMailSender;
import br.com.devbeise.spring_boot_kanban.functional.support.ScenarioState;
import br.com.devbeise.spring_boot_kanban.functional.support.ScenarioState.Actor;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Registration, login with email 2FA, refresh token and password reset. */
public class AuthSteps {

    @Autowired private ApiClient api;
    @Autowired private Accounts accounts;
    @Autowired private CapturingMailSender mailSender;
    @Autowired private ScenarioState state;

    // ---------- registration and login ----------

    @Given("{user} has registered with the password {string}")
    public void hasRegistered(String name, String password) {
        accounts.register(name, password);
    }

    @Given("{user} is a registered user who has logged in")
    public void isRegisteredAndLoggedIn(String name) {
        accounts.registerAndLogIn(name);
    }

    @Given("the following users have registered and logged in:")
    public void usersHaveRegisteredAndLoggedIn(List<String> names) {
        names.forEach(accounts::registerAndLogIn);
    }

    @When("{user} logs in with the password {string}")
    public void logsIn(String name, String password) {
        state.setLastResponse(accounts.login(state.actor(name), password));
    }

    @Given("{user} has entered the password {string} and was asked for a verification code")
    public void hasEnteredPasswordAndWasAskedForCode(String name, String password) {
        logsIn(name, password);
        isAskedForVerificationCode(name);
    }

    @Then("{user} is asked for a verification code")
    public void isAskedForVerificationCode(String name) {
        ApiResponse response = state.lastResponse().expectStatus(200);
        assertThat(response.<Boolean>read("$.requiresTwoFactor")).isTrue();
        assertThat(response.<Object>read("$.accessToken")).isNull();
    }

    @Then("{user} has received a verification code by email")
    public void hasReceivedVerificationCode(String name) {
        assertThat(mailSender.latestVerificationCode(state.actor(name).email())).matches("\\d{6}");
    }

    @When("{user} confirms the login with the code from the email")
    public void confirmsWithEmailedCode(String name) {
        Actor actor = state.actor(name);
        state.setLastResponse(accounts.confirmLogin(actor, mailSender.latestVerificationCode(actor.email())));
    }

    @When("{user} confirms the login with a wrong code")
    public void confirmsWithWrongCode(String name) {
        Actor actor = state.actor(name);
        String rightCode = mailSender.latestVerificationCode(actor.email());
        String wrongCode = String.format("%06d", (Integer.parseInt(rightCode) + 1) % 1_000_000);
        state.setLastResponse(accounts.confirmLogin(actor, wrongCode));
    }

    @Then("{user} is logged in")
    public void isLoggedIn(String name) {
        accounts.keepTokens(state.actor(name), state.lastResponse().expectStatus(200));
    }

    @Then("{user} is not logged in")
    public void isNotLoggedIn(String name) {
        noAccessTokenIsReturned();
    }

    @Then("no access token is returned")
    public void noAccessTokenIsReturned() {
        assertThat(state.lastResponse().body()).doesNotContain("accessToken\":\"");
    }

    @When("{user} renews the session with the refresh token")
    public void renewsSession(String name) {
        Actor actor = state.actor(name);
        state.setLastResponse(api.post(null, Map.of("refreshToken", actor.refreshToken()), "/api/auth/refresh"));
    }

    @Then("{user} receives a new access token")
    public void receivesNewAccessToken(String name) {
        ApiResponse response = state.lastResponse().expectStatus(200);
        String accessToken = response.readString("$.accessToken");
        assertThat(accessToken).isNotBlank();
        state.actor(name).setAccessToken(accessToken);
    }

    @Then("the new access token of {user} opens the profile of {user}")
    public void newAccessTokenOpensProfile(String tokenOwner, String profileOwner) {
        ApiResponse profile = accounts.profile(state.actor(tokenOwner).accessToken()).expectStatus(200);
        assertThat(profile.readString("$.email")).isEqualTo(state.actor(profileOwner).email());
    }

    // ---------- password reset ----------

    @When("{user} asks for a password reset")
    public void asksForPasswordReset(String name) {
        state.setLastResponse(api.post(null, Map.of("email", state.actor(name).email()), "/api/auth/forgot-password"));
    }

    @Then("{user} receives a password reset link by email")
    public void receivesPasswordResetLink(String name) {
        state.setPasswordResetToken(mailSender.awaitPasswordResetToken(state.actor(name).email()));
    }

    @When("{user} sets the new password {string} using the link from the email")
    public void setsNewPassword(String name, String newPassword) {
        state.setLastResponse(api.post(null,
                Map.of("token", state.passwordResetToken(), "newPassword", newPassword),
                "/api/auth/reset-password"));
    }

    @Given("{user} has reset the password to {string} using the link from the email")
    public void hasResetPassword(String name, String newPassword) {
        asksForPasswordReset(name);
        state.lastResponse().expectStatus(200);
        receivesPasswordResetLink(name);
        setsNewPassword(name, newPassword);
        state.lastResponse().expectStatus(200);
    }

    @Then("{user} can log in with the password {string}")
    public void canLogIn(String name, String password) {
        accounts.logIn(state.actor(name), password);
    }

    @Then("{user} cannot log in with the password {string}")
    public void cannotLogIn(String name, String password) {
        accounts.login(state.actor(name), password).expectStatus(401);
    }
}
