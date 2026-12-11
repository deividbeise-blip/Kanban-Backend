package br.com.devbeise.spring_boot_kanban.mcp;

import br.com.devbeise.spring_boot_kanban.PostgresIntegrationTest;
import br.com.devbeise.spring_boot_kanban.config.TokenProvider;
import br.com.devbeise.spring_boot_kanban.database.model.PersonalAccessToken;
import br.com.devbeise.spring_boot_kanban.database.model.Team;
import br.com.devbeise.spring_boot_kanban.database.model.TeamMember;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.PersonalAccessTokenRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TaskRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamMemberRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.support.AbstractMessageChannel;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The MCP endpoint end to end: real HTTP on a random port, real PostgreSQL, real in-memory broker.
 * Covers the personal access token REST endpoints, the /mcp authentication rules, the tools and the audit log.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "jwt.secret=test-only-secret-with-at-least-32-bytes-0123456789",
        "spring.mail.username=test@example.com",
        "spring.mail.password=test"
})
@ExtendWith(OutputCaptureExtension.class)
class McpEndpointIntegrationTest extends PostgresIntegrationTest {

    @LocalServerPort private int port;

    @Autowired private UserRepository userRepository;
    @Autowired private TeamRepository teamRepository;
    @Autowired private TeamMemberRepository teamMemberRepository;
    @Autowired private TaskRepository taskRepository;
    @Autowired private PersonalAccessTokenRepository tokenRepository;
    @Autowired private TokenProvider tokenProvider;
    @Autowired @Qualifier("brokerChannel") private AbstractMessageChannel brokerChannel;

    private final List<Message<?>> brokerMessages = new CopyOnWriteArrayList<>();
    private final ChannelInterceptor recorder = new ChannelInterceptor() {
        @Override
        public Message<?> preSend(Message<?> message, MessageChannel channel) {
            brokerMessages.add(message);
            return message;
        }
    };

    private RestClient rest;
    private McpTestClient mcp;

    private User master;
    private User member;
    private User outsider;
    private Team team;

    @BeforeEach
    void setUp() {
        rest = RestClient.builder().baseUrl("http://localhost:" + port)
                .requestFactory(new JdkClientHttpRequestFactory()).build();
        mcp = new McpTestClient(port);

        master = user("Ana");
        member = user("Bruno");
        outsider = user("Zed");
        team = teamRepository.save(Team.builder().name("Apollo").master(master).build());
        join(team, master);
        join(team, member);

        brokerChannel.addInterceptor(recorder);
    }

    @AfterEach
    void tearDown() {
        brokerChannel.removeInterceptor(recorder);
    }

    // ---------- personal access tokens (REST, JWT) ----------

    @Test
    void creationReturnsRawTokenOnceAndOnlyTheHashIsStored() throws Exception {
        Http created = post(jwt(master), "/api/tokens", "{\"name\":\"Claude Code\"}");

        assertThat(created.status()).isEqualTo(201);
        String raw = JsonPath.read(created.body(), "$.token");
        assertThat(raw).startsWith("kbn_");

        Long id = ((Number) JsonPath.read(created.body(), "$.id")).longValue();
        PersonalAccessToken stored = tokenRepository.findById(id).orElseThrow();
        assertThat(stored.getTokenHash()).isEqualTo(sha256(raw)).isNotEqualTo(raw);
        assertThat(stored.getTokenPrefix()).isEqualTo(raw.substring(0, 12));
        assertThat(stored.getRevokedAt()).isNull();
    }

    @Test
    void listNeverExposesTheRawTokenOrTheHash() throws Exception {
        String raw = createPat(master, "Laptop");

        Http list = get(jwt(master), "/api/tokens");

        assertThat(list.status()).isEqualTo(200);
        assertThat(list.body()).doesNotContain(raw).doesNotContain(sha256(raw))
                .doesNotContain("\"token\"").doesNotContain("tokenHash");
        assertThat(JsonPath.<List<String>>read(list.body(), "$[*].name")).containsExactly("Laptop");
        assertThat(JsonPath.<String>read(list.body(), "$[0].tokenPrefix")).isEqualTo(raw.substring(0, 12));
    }

    @Test
    void atMostFiveActiveTokensPerUser() {
        for (int i = 1; i <= 5; i++) {
            createPat(master, "Token " + i);
        }

        Http sixth = post(jwt(master), "/api/tokens", "{\"name\":\"Token 6\"}");
        assertThat(sixth.status()).isEqualTo(409);
        assertThat(sixth.body()).contains("5 active tokens");

        Long firstId = ((Number) JsonPath.read(get(jwt(master), "/api/tokens").body(), "$[0].id")).longValue();
        assertThat(delete(jwt(master), "/api/tokens/" + firstId).status()).isEqualTo(204);
        assertThat(post(jwt(master), "/api/tokens", "{\"name\":\"Token 6\"}").status()).isEqualTo(201);
    }

    @Test
    void aUserCannotRevokeSomeoneElsesToken() {
        createPat(master, "Laptop");
        Long id = ((Number) JsonPath.read(get(jwt(master), "/api/tokens").body(), "$[0].id")).longValue();

        assertThat(delete(jwt(outsider), "/api/tokens/" + id).status()).isEqualTo(404);
        assertThat(tokenRepository.findById(id).orElseThrow().getRevokedAt()).isNull();
    }

    // ---------- /mcp authentication ----------

    @Test
    void mcpRejectsMissingToken() {
        assertThat(mcp.listTools(null).status()).isEqualTo(401);
    }

    @Test
    void mcpRejectsInvalidToken() {
        assertThat(mcp.listTools("kbn_this-token-does-not-exist-0123456789").status()).isEqualTo(401);
        assertThat(mcp.listTools("garbage").status()).isEqualTo(401);
    }

    @Test
    void mcpRejectsRevokedToken() {
        String raw = createPat(master, "Laptop");
        assertThat(mcp.listTools(raw).status()).isEqualTo(200);

        Long id = ((Number) JsonPath.read(get(jwt(master), "/api/tokens").body(), "$[0].id")).longValue();
        delete(jwt(master), "/api/tokens/" + id);

        McpTestClient.Response response = mcp.listTools(raw);
        assertThat(response.status()).isEqualTo(401);
        assertThat(response.body()).contains("Invalid or revoked personal access token.");
    }

    @Test
    void mcpRejectsNormalJwt() {
        McpTestClient.Response response = mcp.listTools(jwt(master));

        assertThat(response.status()).isEqualTo(401);
        assertThat(response.body()).contains("only accepts personal access tokens");
    }

    @Test
    void personalAccessTokenIsRejectedOnTheRestApi() {
        String raw = createPat(master, "Laptop");

        assertThat(get(raw, "/api/users/me").status()).isEqualTo(401);
        assertThat(get(raw, "/api/teams/mine").status()).isEqualTo(401);
        assertThat(get(raw, "/api/tokens").status()).isEqualTo(401);
        assertThat(post(raw, "/api/tokens", "{\"name\":\"Escalation\"}").status()).isEqualTo(401);
    }

    @Test
    void usingATokenRecordsLastUsedAt() {
        String raw = createPat(master, "Laptop");
        assertThat(onlyTokenOf(master).getLastUsedAt()).isNull();

        mcp.listTools(raw);

        assertThat(onlyTokenOf(master).getLastUsedAt()).isNotNull();
    }

    @Test
    void rateLimitRefusesTheSixtyFirstRequestInAMinute() {
        String raw = createPat(master, "Busy assistant");
        for (int i = 0; i < 60; i++) {
            assertThat(mcp.listTools(raw).status()).isEqualTo(200);
        }

        McpTestClient.Response refused = mcp.listTools(raw);

        assertThat(refused.status()).isEqualTo(429);
        assertThat(refused.retryAfter()).isNotBlank();
        assertThat(refused.body()).contains("Rate limit exceeded: at most 60 MCP requests per minute per token");
    }

    // ---------- tools ----------

    @Test
    void toolListContainsOnlyTheExposedTools() {
        McpTestClient.Response response = mcp.listTools(createPat(master, "Laptop"));

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.<List<String>>read("$.result.tools[*].name")).containsExactlyInAnyOrder(
                "list_teams", "get_board", "list_members", "create_team", "invite_member",
                "create_task", "update_task", "move_task", "assign_task", "unassign_task", "delete_task");
        assertThat(response.<List<String>>read("$.result.tools[*].description")).allSatisfy(
                description -> assertThat(description).hasSizeGreaterThan(80));

        String createTask = "$.result.tools[?(@.name == 'create_task')].inputSchema";
        assertThat(response.<List<Map<String, Object>>>read(createTask + ".properties").getFirst()).containsOnlyKeys(
                "teamId", "title", "description", "column", "assigneeUserId");
        assertThat(response.<List<List<String>>>read(createTask + ".required").getFirst())
                .containsExactlyInAnyOrder("teamId", "title");
        assertThat(response.<List<Boolean>>read("$.result.tools[?(@.name == 'delete_task')].annotations.destructiveHint"))
                .containsExactly(true);
    }

    @Test
    void memberCreatesMovesAndAssignsATaskThroughMcp() {
        String pat = createPat(member, "Claude");

        McpTestClient.Response created = mcp.callTool(pat, "create_task",
                Map.of("teamId", team.getId(), "title", "Write release notes")).expectToolSuccess();
        Long taskId = created.toolResultLong("$.id");
        assertThat(created.<String>toolResult("$.column")).isEqualTo("To do");
        assertThat(created.toolResultLong("$.assigneeUserId")).isEqualTo(member.getId());

        mcp.callTool(pat, "move_task", Map.of("taskId", taskId, "column", "doing")).expectToolSuccess();
        mcp.callTool(pat, "assign_task", Map.of("taskId", taskId, "userId", master.getId())).expectToolSuccess();

        // The REST API (what the web app reads) sees the same task.
        Http board = get(jwt(master), "/api/tasks/team/" + team.getId());
        assertThat(JsonPath.<List<String>>read(board.body(), "$[?(@.id == " + taskId + ")].status"))
                .containsExactly("Doing");
        assertThat(JsonPath.<List<Number>>read(board.body(), "$[?(@.id == " + taskId + ")].userId"))
                .extracting(Number::longValue).containsExactly(master.getId());

        // Open boards are updated live: the same board events as the REST API, after commit.
        String topic = "/topic/teams/" + team.getId() + "/board";
        await().untilAsserted(() -> assertThat(brokerMessages.stream()
                .filter(message -> topic.equals(SimpMessageHeaderAccessor.getDestination(message.getHeaders())))
                .map(message -> JsonPath.<String>read(new String((byte[]) message.getPayload(), StandardCharsets.UTF_8), "$.type"))
                .toList()).containsExactly("TASK_CREATED", "TASK_MOVED", "TASK_UPDATED"));
    }

    @Test
    void getBoardReturnsTheColumnsInOrderWithTheirTasks() {
        String pat = createPat(member, "Claude");
        mcp.callTool(pat, "create_task", Map.of("teamId", team.getId(), "title", "A", "column", "Revision"))
                .expectToolSuccess();

        McpTestClient.Response board = mcp.callTool(pat, "get_board", Map.of("teamId", team.getId()))
                .expectToolSuccess();

        assertThat(board.<List<String>>toolResult("$.columns[*].name"))
                .containsExactly("To do", "Doing", "Revision", "Done");
        assertThat(board.<List<String>>toolResult("$.columns[2].tasks[*].title")).containsExactly("A");
        assertThat(board.<String>toolResult("$.teamName")).isEqualTo("Apollo");
    }

    @Test
    void nonMemberGetsAClearError() {
        String pat = createPat(outsider, "Claude");

        McpTestClient.Response board = mcp.callTool(pat, "get_board", Map.of("teamId", team.getId()));
        McpTestClient.Response create = mcp.callTool(pat, "create_task",
                Map.of("teamId", team.getId(), "title", "Sneaky task"));

        assertThat(board.status()).isEqualTo(200);
        assertThat(board.isToolError()).isTrue();
        assertThat(board.toolText()).isEqualTo("You are not a member of this team.");
        assertThat(create.isToolError()).isTrue();
        assertThat(create.toolText()).isEqualTo("You are not a member of this team.");
        assertThat(taskRepository.findAllByTeamId(team.getId())).isEmpty();
    }

    @Test
    void onlyTheMasterCanMoveATaskToDone() {
        String pat = createPat(member, "Claude");
        Long taskId = mcp.callTool(pat, "create_task", Map.of("teamId", team.getId(), "title", "Ship it"))
                .expectToolSuccess().toolResultLong("$.id");

        McpTestClient.Response moved = mcp.callTool(pat, "move_task", Map.of("taskId", taskId, "column", "Done"));

        assertThat(moved.isToolError()).isTrue();
        assertThat(moved.toolText()).isEqualTo("Only the master of this team can put a task in the 'Done' column.");
    }

    @Test
    void deleteTaskWithoutConfirmIsRefused() {
        String pat = createPat(member, "Claude");
        Long taskId = mcp.callTool(pat, "create_task", Map.of("teamId", team.getId(), "title", "Keep me"))
                .expectToolSuccess().toolResultLong("$.id");

        McpTestClient.Response withoutConfirm = mcp.callTool(pat, "delete_task", Map.of("taskId", taskId));
        McpTestClient.Response confirmFalse = mcp.callTool(pat, "delete_task", Map.of("taskId", taskId, "confirm", false));

        assertThat(withoutConfirm.isToolError()).isTrue();
        assertThat(withoutConfirm.toolText()).contains("confirm=true");
        assertThat(confirmFalse.isToolError()).isTrue();
        assertThat(taskRepository.findById(taskId)).isPresent();

        mcp.callTool(pat, "delete_task", Map.of("taskId", taskId, "confirm", true)).expectToolSuccess();
        assertThat(taskRepository.findById(taskId)).isEmpty();
    }

    @Test
    void unassignTaskLeavesTheTaskWithoutAssignee() {
        String pat = createPat(member, "Claude");
        Long taskId = mcp.callTool(pat, "create_task", Map.of("teamId", team.getId(), "title", "Orphan"))
                .expectToolSuccess().toolResultLong("$.id");

        McpTestClient.Response result = mcp.callTool(pat, "unassign_task", Map.of("taskId", taskId))
                .expectToolSuccess();

        assertThat(result.<Object>toolResult("$.assigneeUserId")).isNull();
        assertThat(taskRepository.findById(taskId).orElseThrow().getUser()).isNull();
    }

    @Test
    void createTeamAndInviteMemberThroughMcp() {
        String pat = createPat(master, "Claude");

        Long newTeamId = mcp.callTool(pat, "create_team", Map.of("name", "Gemini"))
                .expectToolSuccess().toolResultLong("$.id");
        McpTestClient.Response invited = mcp.callTool(pat, "invite_member",
                Map.of("teamId", newTeamId, "email", outsider.getEmail())).expectToolSuccess();

        assertThat(invited.<String>toolResult("$.status")).isEqualTo("PENDING");
        assertThat(invited.toolResultLong("$.invitedUserId")).isEqualTo(outsider.getId());

        McpTestClient.Response byMember = mcp.callTool(createPat(member, "Claude"), "invite_member",
                Map.of("teamId", team.getId(), "email", outsider.getEmail()));
        assertThat(byMember.toolText()).isEqualTo("Only the master of this team can do this.");
    }

    @Test
    void everyToolCallIsAuditedWithoutTheTokenOrTheTaskContent(CapturedOutput output) {
        String pat = createPat(member, "Claude");
        Long tokenId = onlyTokenOf(member).getId();

        mcp.callTool(pat, "create_task", Map.of("teamId", team.getId(), "title", "Secret launch plan"))
                .expectToolSuccess();
        mcp.callTool(createPat(outsider, "Claude"), "get_board", Map.of("teamId", team.getId()));

        assertThat(output.getAll())
                .contains("mcp_tool_call tool=create_task userId=" + member.getId() + " tokenId=" + tokenId
                        + " result=success")
                .contains("mcp_tool_call tool=get_board userId=" + outsider.getId())
                .contains("result=error reason=AccessDeniedBusinessException")
                .doesNotContain(pat)
                .doesNotContain("Secret launch plan");
    }

    // ---------- helpers ----------

    private User user(String name) {
        String email = name.toLowerCase() + "-" + UUID.randomUUID() + "@example.com";
        return userRepository.save(User.builder().name(name).email(email).password("x").build());
    }

    private void join(Team team, User user) {
        teamMemberRepository.save(TeamMember.builder().team(team).user(user).joinedAt(LocalDateTime.now()).build());
    }

    private PersonalAccessToken onlyTokenOf(User user) {
        List<PersonalAccessToken> tokens =
                tokenRepository.findAllByUserIdAndRevokedAtIsNullOrderByCreatedAtDesc(user.getId());
        assertThat(tokens).hasSize(1);
        return tokens.getFirst();
    }

    private String jwt(User user) {
        return tokenProvider.gerarToken(user.getEmail());
    }

    private String createPat(User user, String name) {
        Http created = post(jwt(user), "/api/tokens", "{\"name\":\"" + name + "\"}");
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return JsonPath.read(created.body(), "$.token");
    }

    private record Http(int status, String body) {
    }

    private Http get(String bearer, String uri) {
        return exchange(rest.get().uri(uri), bearer);
    }

    private Http delete(String bearer, String uri) {
        return exchange(rest.delete().uri(uri), bearer);
    }

    private Http post(String bearer, String uri, String json) {
        return exchange(rest.post().uri(uri).contentType(MediaType.APPLICATION_JSON).body(json), bearer);
    }

    private Http exchange(RestClient.RequestHeadersSpec<?> request, String bearer) {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
        return request.exchange((req, response) -> new Http(response.getStatusCode().value(),
                StreamUtils.copyToString(response.getBody(), StandardCharsets.UTF_8)));
    }

    private static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
