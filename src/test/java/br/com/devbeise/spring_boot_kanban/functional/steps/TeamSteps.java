package br.com.devbeise.spring_boot_kanban.functional.steps;

import br.com.devbeise.spring_boot_kanban.functional.support.ApiClient;
import br.com.devbeise.spring_boot_kanban.functional.support.ApiResponse;
import br.com.devbeise.spring_boot_kanban.functional.support.ScenarioState;
import br.com.devbeise.spring_boot_kanban.functional.support.ScenarioState.Actor;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Teams, invitations and membership changes. */
public class TeamSteps {

    @Autowired private ApiClient api;
    @Autowired private ScenarioState state;

    // ---------- teams ----------

    @When("{user} creates the team {string}")
    public void createsTeam(String name, String teamName) {
        ApiResponse response = state.setLastResponse(
                api.post(token(name), Map.of("name", teamName), "/api/teams"));
        if (response.status() == 201) {
            state.rememberTeam(teamName, response.readLong("$.id"), name);
        }
    }

    @Given("{user} has created the team {string}")
    public void hasCreatedTeam(String name, String teamName) {
        createsTeam(name, teamName);
        state.lastResponse().expectStatus(201);
    }

    @Then("{user} is (still )the master of the team {string}")
    public void isMasterOfTeam(String name, String teamName) {
        List<Number> masterIds = myTeams(name).readList("$[?(@.id == " + state.teamId(teamName) + ")].masterId");
        assertThat(masterIds).hasSize(1);
        assertThat(masterIds.getFirst().longValue()).isEqualTo(state.actor(name).id());
    }

    @Then("the team {string} appears in the teams of {user}")
    public void teamAppearsInTeamsOf(String teamName, String name) {
        assertThat(teamIdsOf(name)).contains(state.teamId(teamName));
    }

    @Then("the team {string} does not appear in the teams of {user}")
    public void teamDoesNotAppearInTeamsOf(String teamName, String name) {
        assertThat(teamIdsOf(name)).doesNotContain(state.teamId(teamName));
    }

    @Then("{user} is no longer a member of the team {string}")
    public void isNoLongerMember(String name, String teamName) {
        teamDoesNotAppearInTeamsOf(teamName, name);
    }

    @When("{user} deletes the team {string}")
    public void deletesTeam(String name, String teamName) {
        state.setLastResponse(api.delete(token(name), "/api/teams/{id}", state.teamId(teamName)));
    }

    // ---------- invitations ----------

    @When("{user} invites {user} to the team {string} by email")
    public void invitesByEmail(String master, String invited, String teamName) {
        state.setLastResponse(api.post(token(master), Map.of("email", state.actor(invited).email()),
                "/api/teams/{id}/invitations", state.teamId(teamName)));
    }

    @Given("{user} has invited {user} to the team {string}")
    public void hasInvited(String master, String invited, String teamName) {
        invitesByEmail(master, invited, teamName);
        state.lastResponse().expectStatus(201);
    }

    @Then("{user} has a pending invitation to the team {string} from {user}")
    public void hasPendingInvitation(String name, String teamName, String inviter) {
        ApiResponse invitations = myInvitations(name);
        List<String> inviters = invitations.readList(
                "$[?(@.teamId == " + state.teamId(teamName) + " && @.status == 'PENDING')].invitedByName");
        assertThat(inviters).containsExactly(inviter);
    }

    @Then("{user} has no pending invitations")
    public void hasNoPendingInvitations(String name) {
        assertThat(myInvitations(name).<List<Object>>read("$")).isEmpty();
    }

    @Then("the team {string} has no pending invitations")
    public void teamHasNoPendingInvitations(String teamName) {
        ApiResponse response = api.get(token(state.teamCreator(teamName).name()),
                "/api/teams/{id}/invitations", state.teamId(teamName)).expectStatus(200);
        assertThat(response.<List<Object>>read("$")).isEmpty();
    }

    @When("{user} accepts the invitation to the team {string}")
    public void acceptsInvitation(String name, String teamName) {
        state.setLastResponse(api.post(token(name), null,
                "/api/invitations/{id}/accept", invitationIdFor(name, teamName)));
    }

    @When("{user} declines the invitation to the team {string}")
    public void declinesInvitation(String name, String teamName) {
        state.setLastResponse(api.post(token(name), null,
                "/api/invitations/{id}/decline", invitationIdFor(name, teamName)));
    }

    /** The only way into a team: the master invites by email and the user accepts. */
    @Given("{user} has joined the team {string}")
    public void hasJoinedTeam(String name, String teamName) {
        hasInvited(state.teamCreator(teamName).name(), name, teamName);
        acceptsInvitation(name, teamName);
        state.lastResponse().expectStatus(200);
    }

    // ---------- members ----------

    @Then("the members of the team {string} are:")
    public void membersOfTeamAre(String teamName, List<String> expectedNames) {
        ApiResponse response = api.get(token(state.teamCreator(teamName).name()),
                "/api/team-members/team/{id}", state.teamId(teamName)).expectStatus(200);
        assertThat(response.<List<String>>read("$[*].userName")).containsExactlyInAnyOrderElementsOf(expectedNames);
    }

    @When("{user} asks for the members of the team {string}")
    public void asksForMembers(String name, String teamName) {
        state.setLastResponse(api.get(token(name), "/api/team-members/team/{id}", state.teamId(teamName)));
    }

    @When("{user} leaves the team {string}")
    public void leavesTeam(String name, String teamName) {
        state.setLastResponse(api.post(token(name), null, "/api/teams/{id}/leave", state.teamId(teamName)));
    }

    @When("{user} removes {user} from the team {string}")
    public void removesMember(String master, String member, String teamName) {
        state.setLastResponse(api.delete(token(master), "/api/teams/{teamId}/members/{userId}",
                state.teamId(teamName), state.actor(member).id()));
    }

    @When("{user} makes {user} the master of the team {string}")
    public void transfersMasterRole(String master, String newMaster, String teamName) {
        state.setLastResponse(api.post(token(master), Map.of("userId", state.actor(newMaster).id()),
                "/api/teams/{id}/transfer-master", state.teamId(teamName)));
    }

    // ---------- helpers ----------

    private ApiResponse myTeams(String name) {
        return api.get(token(name), "/api/teams/mine").expectStatus(200);
    }

    private List<Long> teamIdsOf(String name) {
        return myTeams(name).<List<Number>>read("$[*].id").stream().map(Number::longValue).toList();
    }

    private ApiResponse myInvitations(String name) {
        return api.get(token(name), "/api/invitations/mine").expectStatus(200);
    }

    private Long invitationIdFor(String name, String teamName) {
        List<Number> ids = myInvitations(name).readList("$[?(@.teamId == " + state.teamId(teamName) + ")].id");
        assertThat(ids).as("pending invitations of %s to %s", name, teamName).hasSize(1);
        return ids.getFirst().longValue();
    }

    private String token(String name) {
        Actor actor = state.actor(name);
        return actor.accessToken();
    }
}
