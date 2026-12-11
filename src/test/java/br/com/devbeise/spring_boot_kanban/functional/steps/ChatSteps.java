package br.com.devbeise.spring_boot_kanban.functional.steps;

import br.com.devbeise.spring_boot_kanban.functional.support.ApiClient;
import br.com.devbeise.spring_boot_kanban.functional.support.ApiResponse;
import br.com.devbeise.spring_boot_kanban.functional.support.ScenarioState;
import br.com.devbeise.spring_boot_kanban.functional.support.StompConnection;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Team chat: messages are sent over STOMP (as the frontend does) and the history is read over REST.
 */
public class ChatSteps {

    private static final Duration DELIVERY_TIMEOUT = Duration.ofSeconds(StompConnection.TIMEOUT_SECONDS);
    // Text of the STOMP ERROR frame sent by the server to a user who is not a member of the team.
    private static final String NOT_A_MEMBER_ERROR = "Você não faz parte desta equipe.";

    @Autowired private ApiClient api;
    @Autowired private ScenarioState state;
    @Autowired private JdbcTemplate jdbcTemplate;

    /** Sends over WebSocket, then waits until the message is in the history, so the order is deterministic. */
    @When("{user} sends the chat message {string} to the team {string}")
    public void sendsChatMessage(String name, String content, String teamName) {
        connectionOf(name).send(chatDestination(teamName), chatPayload(content));

        // Awaitility polls on another thread, where scenario-scoped state is not available: resolve it first.
        String token = token(name);
        Long teamId = state.teamId(teamName);
        await().atMost(DELIVERY_TIMEOUT).untilAsserted(() ->
                assertThat(api.get(token, "/api/teams/{id}/messages", teamId).<List<String>>read("$.messages[*].content"))
                        .contains(content));
    }

    @Given("{user} has sent the chat message {string} to the team {string}")
    public void hasSentChatMessage(String name, String content, String teamName) {
        sendsChatMessage(name, content, teamName);
    }

    @When("{user} tries to send the chat message {string} to the team {string}")
    public void triesToSendChatMessage(String name, String content, String teamName) {
        connectionOf(name).send(chatDestination(teamName), chatPayload(content));
    }

    @Then("the chat server refuses the message of {user} because {user} is not a member of the team")
    public void chatServerRefusesMessage(String name, String sameName) {
        assertThat(sameName).isEqualTo(name);
        assertThat(state.connection(name).awaitError()).isEqualTo(NOT_A_MEMBER_ERROR);
    }

    @When("{user} asks for the chat history of the team {string}")
    public void asksForChatHistory(String name, String teamName) {
        state.setLastResponse(api.get(token(name), "/api/teams/{id}/messages", state.teamId(teamName)));
    }

    @Then("the chat history of the team {string} seen by {user} is:")
    public void chatHistoryIs(String teamName, String name, List<Map<String, String>> expected) {
        ApiResponse history = history(name, teamName).expectStatus(200);
        List<String> senders = history.read("$.messages[*].senderName");
        List<String> contents = history.read("$.messages[*].content");

        assertThat(senders).containsExactlyElementsOf(expected.stream().map(row -> row.get("sender")).toList());
        assertThat(contents).containsExactlyElementsOf(expected.stream().map(row -> row.get("message")).toList());
    }

    @Then("the chat history of the team {string} seen by {user} is empty")
    public void chatHistoryIsEmpty(String teamName, String name) {
        assertThat(history(name, teamName).<List<Object>>read("$.messages")).isEmpty();
    }

    /**
     * The API has no way to look at the chat of a deleted team (it answers 403 for a team that does not
     * exist), so this single check reads the database directly. Read-only, and used nowhere else.
     */
    @Then("no chat messages of the team {string} are left")
    public void noChatMessagesLeft(String teamName) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from chat_messages where team_id = ?", Integer.class, state.teamId(teamName));
        assertThat(count).isZero();
    }

    // ---------- helpers ----------

    private ApiResponse history(String name, String teamName) {
        return api.get(token(name), "/api/teams/{id}/messages", state.teamId(teamName));
    }

    private StompConnection connectionOf(String name) {
        StompConnection connection = state.connection(name);
        if (connection == null) {
            connection = StompConnection.open(api.port(), token(name));
            state.rememberConnection(name, connection);
        }
        return connection;
    }

    private String chatDestination(String teamName) {
        return "/app/teams/" + state.teamId(teamName) + "/chat";
    }

    private static String chatPayload(String content) {
        return "{\"content\":\"" + content.replace("\\", "\\\\").replace("\"", "\\\"") + "\"}";
    }

    private String token(String name) {
        return state.actor(name).accessToken();
    }
}
