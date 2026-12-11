package br.com.devbeise.spring_boot_kanban.functional.steps;

import br.com.devbeise.spring_boot_kanban.dto.GoogleUserInfo;
import br.com.devbeise.spring_boot_kanban.exception.InvalidTokenException;
import br.com.devbeise.spring_boot_kanban.functional.support.Accounts;
import br.com.devbeise.spring_boot_kanban.functional.support.ApiClient;
import br.com.devbeise.spring_boot_kanban.functional.support.ApiResponse;
import br.com.devbeise.spring_boot_kanban.functional.support.CapturingMailSender;
import br.com.devbeise.spring_boot_kanban.functional.support.ScenarioState;
import br.com.devbeise.spring_boot_kanban.functional.support.ScenarioState.Actor;
import br.com.devbeise.spring_boot_kanban.service.GoogleIdTokenVerifier;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Google sign-in. Only the verification of the Google ID token is replaced (a Mockito mock stands in
 * for Google); the rest of the flow, from the HTTP endpoint to the database, is the real one.
 */
public class GoogleSignInSteps {

    @Autowired private ApiClient api;
    @Autowired private Accounts accounts;
    @Autowired private CapturingMailSender mailSender;
    @Autowired private GoogleIdTokenVerifier googleIdTokenVerifier;
    @Autowired private ScenarioState state;

    @Given("{user} has a Google account")
    public void hasGoogleAccount(String name) {
        Actor actor = state.actor(name);
        when(googleIdTokenVerifier.verify(googleTokenOf(actor)))
                .thenReturn(new GoogleUserInfo(actor.email(), actor.name(), true));
    }

    @Given("Google rejects the token {string}")
    public void googleRejectsToken(String token) {
        when(googleIdTokenVerifier.verify(token))
                .thenThrow(new InvalidTokenException("Token do Google inválido ou expirado."));
    }

    @When("{user} signs in with Google")
    public void signsInWithGoogle(String name) {
        signInWithToken(googleTokenOf(state.actor(name)));
    }

    @When("someone signs in with the Google token {string}")
    public void someoneSignsInWithToken(String token) {
        signInWithToken(token);
    }

    @Given("{user} has signed in with Google for the first time")
    public void hasSignedInWithGoogle(String name) {
        hasGoogleAccount(name);
        signsInWithGoogle(name);
        isSignedInWithoutVerificationCode(name);
    }

    @Then("{user} is signed in without a verification code")
    public void isSignedInWithoutVerificationCode(String name) {
        Actor actor = state.actor(name);
        accounts.keepTokens(actor, state.lastResponse().expectStatus(200));

        ApiResponse profile = accounts.profile(actor.accessToken()).expectStatus(200);
        assertThat(profile.readString("$.name")).isEqualTo(actor.name());
    }

    @Then("{user} is signed in to the account created at registration")
    public void isSignedInToRegisteredAccount(String name) {
        Actor actor = state.actor(name);
        assertThat(actor.registeredId()).as("%s registered with a password first", name).isNotNull();
        ApiResponse profile = accounts.profile(actor.accessToken()).expectStatus(200);
        assertThat(profile.readLong("$.id")).isEqualTo(actor.registeredId());
        assertThat(profile.readString("$.email")).isEqualTo(actor.email());
    }

    @Then("no email was sent to {user}")
    public void noEmailWasSent(String name) {
        assertThat(mailSender.sentTo(state.actor(name).email())).isEmpty();
    }

    private void signInWithToken(String token) {
        state.setLastResponse(api.post(null, Map.of("idToken", token), "/api/auth/google"));
    }

    private static String googleTokenOf(Actor actor) {
        return "google-id-token-of-" + actor.name().toLowerCase(Locale.ROOT);
    }
}
