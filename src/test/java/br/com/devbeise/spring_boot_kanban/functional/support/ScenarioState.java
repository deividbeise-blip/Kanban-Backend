package br.com.devbeise.spring_boot_kanban.functional.support;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What a scenario has created so far, by the names used in the feature files: users, teams, tasks and
 * open WebSocket connections, plus the last HTTP response. Scenario scoped: each scenario starts empty.
 */
public class ScenarioState {

    private final Map<String, Actor> actors = new HashMap<>();
    private final Map<String, Long> teamIds = new HashMap<>();
    private final Map<String, String> teamCreators = new HashMap<>();
    private final Map<String, Long> taskIds = new HashMap<>();
    private final Map<String, String> taskTeams = new HashMap<>();
    private final Map<String, StompConnection> connections = new HashMap<>();
    private final List<StompConnection> allConnections = new ArrayList<>();
    private ApiResponse lastResponse;
    private String passwordResetToken;

    public Actor actor(String name) {
        return actors.computeIfAbsent(name, Actor::new);
    }

    public void rememberTeam(String name, Long id, String creator) {
        teamIds.put(name, id);
        teamCreators.put(name, creator);
    }

    public Long teamId(String name) {
        Long id = teamIds.get(name);
        if (id == null) {
            throw new IllegalStateException("Unknown team in this scenario: " + name);
        }
        return id;
    }

    /** The user who created the team: used to look at the team from the inside (board, members). */
    public Actor teamCreator(String teamName) {
        teamId(teamName);
        return actor(teamCreators.get(teamName));
    }

    public void rememberTask(String title, Long id, String teamName) {
        taskIds.put(title, id);
        taskTeams.put(title, teamName);
    }

    /** The name of the team the task was created on. */
    public String teamOfTask(String title) {
        taskId(title);
        return taskTeams.get(title);
    }

    public Long taskId(String title) {
        Long id = taskIds.get(title);
        if (id == null) {
            throw new IllegalStateException("Unknown task in this scenario: " + title);
        }
        return id;
    }

    public StompConnection connection(String actorName) {
        return connections.get(actorName);
    }

    public void rememberConnection(String actorName, StompConnection connection) {
        connections.put(actorName, connection);
        allConnections.add(connection);
    }

    public void closeConnections() {
        allConnections.forEach(StompConnection::close);
        allConnections.clear();
        connections.clear();
    }

    public ApiResponse lastResponse() {
        if (lastResponse == null) {
            throw new IllegalStateException("No request was made in this scenario yet.");
        }
        return lastResponse;
    }

    public ApiResponse setLastResponse(ApiResponse response) {
        this.lastResponse = response;
        return response;
    }

    public String passwordResetToken() {
        return passwordResetToken;
    }

    public void setPasswordResetToken(String passwordResetToken) {
        this.passwordResetToken = passwordResetToken;
    }

    /** A person in the scenario. The email is derived from the name: "Alice" is alice@example.com. */
    public static class Actor {
        private final String name;
        private final String email;
        private Long id;
        private Long registeredId;
        private String accessToken;
        private String refreshToken;

        Actor(String name) {
            this.name = name;
            this.email = name.toLowerCase(Locale.ROOT) + "@example.com";
        }

        public String name() {
            return name;
        }

        public String email() {
            return email;
        }

        public Long id() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        /** The id returned by the registration endpoint (null for users created through Google). */
        public Long registeredId() {
            return registeredId;
        }

        public void setRegisteredId(Long registeredId) {
            this.registeredId = registeredId;
        }

        public String accessToken() {
            if (accessToken == null) {
                throw new IllegalStateException(name + " is not logged in.");
            }
            return accessToken;
        }

        public void setAccessToken(String accessToken) {
            this.accessToken = accessToken;
        }

        public String refreshToken() {
            return refreshToken;
        }

        public void setRefreshToken(String refreshToken) {
            this.refreshToken = refreshToken;
        }
    }
}
