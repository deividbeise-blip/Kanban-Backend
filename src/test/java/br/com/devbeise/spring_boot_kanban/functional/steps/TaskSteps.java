package br.com.devbeise.spring_boot_kanban.functional.steps;

import br.com.devbeise.spring_boot_kanban.functional.support.ApiClient;
import br.com.devbeise.spring_boot_kanban.functional.support.ApiResponse;
import br.com.devbeise.spring_boot_kanban.functional.support.ScenarioState;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Tasks on the team board, through the REST API. */
public class TaskSteps {

    @Autowired private ApiClient api;
    @Autowired private ScenarioState state;

    @When("{user} creates the task {string} on the team {string} assigned to {user}")
    public void createsTask(String name, String title, String teamName, String assignee) {
        ApiResponse response = state.setLastResponse(api.post(token(name),
                Map.of("title", title, "teamId", state.teamId(teamName), "userId", state.actor(assignee).id()),
                "/api/tasks"));
        if (response.status() == 201) {
            state.rememberTask(title, response.readLong("$.id"), teamName);
        }
    }

    @Given("{user} has created the task {string} on the team {string} assigned to {user}")
    public void hasCreatedTask(String name, String title, String teamName, String assignee) {
        createsTask(name, title, teamName, assignee);
        state.lastResponse().expectStatus(201);
    }

    /** Changes only the title: the description and the assignee are sent back as they are. */
    @When("{user} renames the task {string} to {string}")
    public void renamesTask(String name, String title, String newTitle) {
        Long taskId = state.taskId(title);
        String teamName = state.teamOfTask(title);
        ApiResponse board = api.get(token(name), "/api/tasks/team/{id}", state.teamId(teamName))
                .expectStatus(200);
        Map<String, Object> task = board.<List<Map<String, Object>>>read("$[?(@.id == " + taskId + ")]").getFirst();

        Map<String, Object> body = new HashMap<>();
        body.put("title", newTitle);
        body.put("description", task.get("description"));
        body.put("userId", task.get("userId"));
        state.setLastResponse(api.put(token(name), body, "/api/tasks/{id}", taskId));
        if (state.lastResponse().isSuccessful()) {
            state.rememberTask(newTitle, taskId, teamName);
        }
    }

    @When("{user} moves the task {string} to {string}")
    public void movesTask(String name, String title, String status) {
        state.setLastResponse(api.patch(token(name), "/api/tasks/{id}/status?status={status}",
                state.taskId(title), status));
    }

    @When("{user} deletes the task {string}")
    public void deletesTask(String name, String title) {
        state.setLastResponse(api.delete(token(name), "/api/tasks/{id}", state.taskId(title)));
    }

    // ---------- attempts by people outside the team ----------

    @When("{user} tries to create a task on the team {string}")
    public void triesToCreateTask(String name, String teamName) {
        createsTask(name, "Task from outside", teamName, name);
    }

    @When("{user} tries to edit the task {string}")
    public void triesToEditTask(String name, String title) {
        state.setLastResponse(api.put(token(name),
                Map.of("title", "Edited from outside", "userId", state.actor(name).id()),
                "/api/tasks/{id}", state.taskId(title)));
    }

    @When("{user} tries to move the task {string} to {string}")
    public void triesToMoveTask(String name, String title, String status) {
        movesTask(name, title, status);
    }

    @When("{user} tries to delete the task {string}")
    public void triesToDeleteTask(String name, String title) {
        deletesTask(name, title);
    }

    @When("{user} tries to view the board of the team {string}")
    public void triesToViewBoard(String name, String teamName) {
        state.setLastResponse(api.get(token(name), "/api/tasks/team/{id}", state.teamId(teamName)));
    }

    // ---------- what the board shows (seen by the team's creator) ----------

    @Then("the board of the team {string} shows the task {string} in {string} assigned to {user}")
    public void boardShowsTaskAssignedTo(String teamName, String title, String status, String assignee) {
        Map<String, Object> task = taskOnBoard(teamName, title);
        assertThat(task.get("status")).isEqualTo(status);
        assertThat(((Number) task.get("userId")).longValue()).isEqualTo(state.actor(assignee).id());
        assertThat(task.get("userName")).isEqualTo(assignee);
    }

    @Then("the board of the team {string} shows the task {string} without an assignee")
    public void boardShowsTaskWithoutAssignee(String teamName, String title) {
        Map<String, Object> task = taskOnBoard(teamName, title);
        assertThat(task.get("userId")).isNull();
        assertThat(task.get("userName")).isNull();
    }

    @Then("the board of the team {string} has no task {string}")
    public void boardHasNoTask(String teamName, String title) {
        assertThat(board(teamName).<List<String>>read("$[*].title")).doesNotContain(title);
    }

    /** No endpoint lists deleted things, so this edits the task: a task that is gone answers 404. */
    @Then("the task {string} no longer exists")
    public void taskNoLongerExists(String title) {
        String creator = state.teamCreator(state.teamOfTask(title)).name();
        api.put(token(creator), Map.of("title", "Probe", "userId", state.actor(creator).id()),
                "/api/tasks/{id}", state.taskId(title)).expectStatus(404);
    }

    // ---------- helpers ----------

    private Map<String, Object> taskOnBoard(String teamName, String title) {
        List<Map<String, Object>> matches = board(teamName).read("$[?(@.title == '" + title + "')]");
        assertThat(matches).as("tasks titled '%s' on the board of %s", title, teamName).hasSize(1);
        return matches.getFirst();
    }

    private ApiResponse board(String teamName) {
        return api.get(token(state.teamCreator(teamName).name()), "/api/tasks/team/{id}", state.teamId(teamName))
                .expectStatus(200);
    }

    private String token(String name) {
        return state.actor(name).accessToken();
    }
}
