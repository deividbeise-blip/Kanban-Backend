package br.com.devbeise.spring_boot_kanban.functional.steps;

import br.com.devbeise.spring_boot_kanban.functional.support.ApiClient;
import br.com.devbeise.spring_boot_kanban.functional.support.ApiResponse;
import br.com.devbeise.spring_boot_kanban.functional.support.ScenarioState;
import br.com.devbeise.spring_boot_kanban.mcp.McpTestClient;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Personal access tokens (REST, with the user's JWT) and the AI assistant that uses them on the MCP
 * endpoint. "Alice's assistant" calls the MCP endpoint with the last token Alice created.
 */
public class McpSteps {

    @Autowired private ApiClient api;
    @Autowired private ScenarioState state;

    private McpTestClient mcp;
    private final Map<String, String> latestTokenOf = new HashMap<>();
    private McpTestClient.Response lastMcpResponse;

    // ---------- personal access tokens ----------

    @When("{user} creates a personal access token named {string}")
    public void createsToken(String name, String tokenName) {
        ApiResponse response = state.setLastResponse(
                api.post(jwt(name), Map.of("name", tokenName), "/api/tokens"));
        if (response.status() == 201) {
            latestTokenOf.put(name, response.readString("$.token"));
        }
    }

    @Given("{user} has created a personal access token named {string}")
    public void hasCreatedToken(String name, String tokenName) {
        createsToken(name, tokenName);
        state.lastResponse().expectStatus(201);
    }

    @Then("the personal access token of {user} is shown only when it is created")
    public void tokenIsShownOnlyAtCreation(String name) {
        String rawToken = latestTokenOf.get(name);
        assertThat(rawToken).startsWith("kbn_");

        ApiResponse list = api.get(jwt(name), "/api/tokens").expectStatus(200);
        assertThat(list.readList("$[*].tokenPrefix")).contains(rawToken.substring(0, 12));
        assertThat(list.body()).doesNotContain(rawToken).doesNotContain("\"token\"");
    }

    @When("{user} revokes the personal access token {string}")
    public void revokesToken(String name, String tokenName) {
        ApiResponse list = api.get(jwt(name), "/api/tokens").expectStatus(200);
        List<Number> ids = list.readList("$[?(@.name == '" + tokenName + "')].id");
        assertThat(ids).as("active token named %s", tokenName).hasSize(1);
        state.setLastResponse(api.delete(jwt(name), "/api/tokens/{id}", ids.getFirst().longValue()));
    }

    // ---------- the assistant on the MCP endpoint ----------

    @When("{user}'s assistant lists the teams through MCP")
    public void assistantListsTeams(String name) {
        callTool(name, "list_teams", Map.of());
    }

    @When("{user}'s assistant asks for the board of the team {string} through MCP")
    public void assistantGetsBoard(String name, String teamName) {
        callTool(name, "get_board", Map.of("teamId", state.teamId(teamName)));
    }

    @When("{user}'s assistant creates the task {string} on the team {string} through MCP")
    public void assistantCreatesTask(String name, String title, String teamName) {
        McpTestClient.Response response = callTool(name, "create_task",
                Map.of("teamId", state.teamId(teamName), "title", title));
        if (response.status() == 200 && !response.isToolError()) {
            state.rememberTask(title, response.toolResultLong("$.id"), teamName);
        }
    }

    @When("{user}'s assistant moves the task {string} to {string} through MCP")
    public void assistantMovesTask(String name, String title, String column) {
        callTool(name, "move_task", Map.of("taskId", state.taskId(title), "column", column));
    }

    @When("{user}'s assistant assigns the task {string} to {user} through MCP")
    public void assistantAssignsTask(String name, String title, String assignee) {
        callTool(name, "assign_task", Map.of("taskId", state.taskId(title), "userId", state.actor(assignee).id()));
    }

    @When("{user}'s assistant deletes the task {string} through MCP without confirming")
    public void assistantDeletesTaskWithoutConfirming(String name, String title) {
        callTool(name, "delete_task", Map.of("taskId", state.taskId(title)));
    }

    @Then("the MCP tool call succeeds")
    public void toolCallSucceeds() {
        lastMcpResponse().expectToolSuccess();
    }

    @Then("the MCP tool call fails with the message {string}")
    public void toolCallFailsWith(String message) {
        assertToolError();
        assertThat(lastMcpResponse().toolText()).isEqualTo(message);
    }

    @Then("the MCP tool call fails with a message containing {string}")
    public void toolCallFailsWithMessageContaining(String text) {
        assertToolError();
        assertThat(lastMcpResponse().toolText()).contains(text);
    }

    @Then("the MCP endpoint rejects the request as unauthorized")
    public void mcpRejectsAsUnauthorized() {
        assertThat(lastMcpResponse().status()).as(lastMcpResponse().body()).isEqualTo(401);
    }

    // ---------- helpers ----------

    private McpTestClient.Response callTool(String name, String tool, Map<String, Object> arguments) {
        String token = latestTokenOf.get(name);
        assertThat(token).as("%s has created a personal access token", name).isNotNull();
        lastMcpResponse = mcp().callTool(token, tool, arguments);
        return lastMcpResponse;
    }

    private void assertToolError() {
        McpTestClient.Response response = lastMcpResponse();
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        assertThat(response.isToolError()).as(response.body()).isTrue();
    }

    private McpTestClient.Response lastMcpResponse() {
        assertThat(lastMcpResponse).as("an MCP request was made in this scenario").isNotNull();
        return lastMcpResponse;
    }

    private McpTestClient mcp() {
        if (mcp == null) {
            mcp = new McpTestClient(api.port());
        }
        return mcp;
    }

    private String jwt(String name) {
        return state.actor(name).accessToken();
    }
}
