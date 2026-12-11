package br.com.devbeise.spring_boot_kanban.functional.steps;

import br.com.devbeise.spring_boot_kanban.functional.support.ApiResponse;
import br.com.devbeise.spring_boot_kanban.functional.support.ScenarioState;
import io.cucumber.java.ParameterType;
import io.cucumber.java.en.Then;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

/** Parameter types and the outcome checks that every feature uses. */
public class CommonSteps {

    @Autowired private ScenarioState state;

    /** A person in the scenario, written as a capitalized first name: Alice, Bob, Carol... */
    @ParameterType("[A-Z][a-z]+")
    public String user(String name) {
        return name;
    }

    /** How a rejected request is described in the features, mapped to its HTTP status. */
    @ParameterType("unauthorized|forbidden|not found|a conflict")
    public Integer rejection(String description) {
        return switch (description) {
            case "unauthorized" -> 401;
            case "forbidden" -> 403;
            case "not found" -> 404;
            case "a conflict" -> 409;
            default -> throw new IllegalArgumentException(description);
        };
    }

    @Then("the request succeeds")
    public void theRequestSucceeds() {
        ApiResponse response = state.lastResponse();
        assertThat(response.isSuccessful()).as("expected a 2xx response, got %s", response).isTrue();
    }

    @Then("the request is rejected as {rejection}")
    public void theRequestIsRejectedAs(Integer status) {
        state.lastResponse().expectStatus(status);
    }
}
