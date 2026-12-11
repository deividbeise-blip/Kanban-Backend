package br.com.devbeise.spring_boot_kanban.functional.support;

import br.com.devbeise.spring_boot_kanban.functional.support.ScenarioState.Actor;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Account journeys through the real API, shared by several step classes: register, log in and,
 * when the API asks for it, confirm the login with the code read from the captured email.
 */
public class Accounts {

    public static final String DEFAULT_PASSWORD = "Secret123!";

    private final ApiClient api;
    private final CapturingMailSender mailSender;
    private final ScenarioState state;

    public Accounts(ApiClient api, CapturingMailSender mailSender, ScenarioState state) {
        this.api = api;
        this.mailSender = mailSender;
        this.state = state;
    }

    public Actor register(String name, String password) {
        Actor actor = state.actor(name);
        ApiResponse response = api.post(null,
                Map.of("name", name, "email", actor.email(), "password", password),
                "/api/users/register");
        response.expectStatus(201);
        actor.setId(response.readLong("$.id"));
        actor.setRegisteredId(actor.id());
        return actor;
    }

    public ApiResponse login(Actor actor, String password) {
        return api.post(null, Map.of("email", actor.email(), "password", password), "/api/auth/login");
    }

    public ApiResponse confirmLogin(Actor actor, String code) {
        return api.post(null, Map.of("email", actor.email(), "code", code), "/api/auth/verify-2fa");
    }

    /** Logs in with the password, completing the email 2FA step when the API requires it. */
    public void logIn(Actor actor, String password) {
        ApiResponse response = login(actor, password).expectStatus(200);
        if (Boolean.TRUE.equals(response.read("$.requiresTwoFactor"))) {
            response = confirmLogin(actor, mailSender.latestVerificationCode(actor.email())).expectStatus(200);
        }
        keepTokens(actor, response);
    }

    public Actor registerAndLogIn(String name) {
        Actor actor = register(name, DEFAULT_PASSWORD);
        logIn(actor, DEFAULT_PASSWORD);
        return actor;
    }

    /** Stores the tokens of a successful login response and checks they really give access. */
    public void keepTokens(Actor actor, ApiResponse response) {
        assertThat(response.<Boolean>read("$.requiresTwoFactor")).isFalse();
        assertThat(response.readString("$.accessToken")).isNotBlank();
        assertThat(response.readString("$.refreshToken")).isNotBlank();
        actor.setAccessToken(response.readString("$.accessToken"));
        actor.setRefreshToken(response.readString("$.refreshToken"));

        ApiResponse profile = profile(actor.accessToken()).expectStatus(200);
        assertThat(profile.readString("$.email")).isEqualTo(actor.email());
        actor.setId(profile.readLong("$.id"));
    }

    public ApiResponse profile(String accessToken) {
        return api.get(accessToken, "/api/users/me");
    }
}
