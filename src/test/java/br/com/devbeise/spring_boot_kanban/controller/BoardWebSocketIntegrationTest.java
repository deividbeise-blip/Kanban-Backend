package br.com.devbeise.spring_boot_kanban.controller;

import br.com.devbeise.spring_boot_kanban.PostgresIntegrationTest;
import br.com.devbeise.spring_boot_kanban.config.TokenProvider;
import br.com.devbeise.spring_boot_kanban.database.model.Task;
import br.com.devbeise.spring_boot_kanban.database.model.Team;
import br.com.devbeise.spring_boot_kanban.database.model.TeamMember;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.TaskRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamMemberRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.UserRepository;
import br.com.devbeise.spring_boot_kanban.service.TaskService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The board topic end to end: real server on a random port, real STOMP client, real PostgreSQL.
 * Same configuration as ChatWebSocketIntegrationTest, so both share one cached Spring context.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "jwt.secret=test-only-secret-with-at-least-32-bytes-0123456789",
        "spring.mail.username=test@example.com",
        "spring.mail.password=test"
})
class BoardWebSocketIntegrationTest extends PostgresIntegrationTest {

    private static final long TIMEOUT_SECONDS = 5;

    @LocalServerPort private int port;

    @Autowired private TokenProvider tokenProvider;
    @Autowired private TaskService taskService;
    @Autowired private UserRepository userRepository;
    @Autowired private TeamRepository teamRepository;
    @Autowired private TeamMemberRepository teamMemberRepository;
    @Autowired private TaskRepository taskRepository;

    private WebSocketStompClient stompClient;
    private User member;
    private User outsider;
    private Team team;

    @BeforeEach
    void setUp() {
        stompClient = new WebSocketStompClient(new StandardWebSocketClient());

        member = createUser("Member");
        outsider = createUser("Outsider");
        team = teamRepository.save(Team.builder().name("Board team").master(member).build());
        teamMemberRepository.save(TeamMember.builder().team(team).user(member).joinedAt(LocalDateTime.now()).build());
    }

    @AfterEach
    void tearDown() {
        stompClient.stop();
    }

    @Test
    void nonMemberCannotSubscribeToTeamBoard() throws Exception {
        RecordingSessionHandler handler = new RecordingSessionHandler();
        StompSession session = connect(tokenFor(outsider), handler).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        RecordingFrameHandler frames = new RecordingFrameHandler();

        session.subscribe(topic(), frames);

        assertEquals("Você não faz parte desta equipe.", handler.awaitError());
        assertNull(frames.poll(), "a rejected subscription must not receive board events");
    }

    @Test
    void clientCannotSendToTeamBoard() throws Exception {
        RecordingSessionHandler handler = new RecordingSessionHandler();
        StompSession session = connect(tokenFor(member), handler).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

        StompHeaders headers = new StompHeaders();
        headers.setDestination(topic());
        headers.setContentType(MimeTypeUtils.APPLICATION_JSON);
        session.send(headers, "{\"type\":\"TASK_DELETED\"}".getBytes(StandardCharsets.UTF_8));

        assertEquals("Destino não permitido.", handler.awaitError());
    }

    @Test
    void memberReceivesTaskChangeMadeThroughService() throws Exception {
        StompSession session = connect(tokenFor(member), new RecordingSessionHandler())
                .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        RecordingFrameHandler frames = new RecordingFrameHandler();
        session.subscribe(topic(), frames);
        Task task = taskRepository.save(Task.builder().title("Card").status("To do").team(team).user(member).build());

        String payload = moveUntilReceived(task, frames);

        assertTrue(payload.contains("\"type\":\"TASK_MOVED\""), payload);
        assertTrue(payload.contains("\"teamId\":" + team.getId()), payload);
        assertTrue(payload.contains("\"taskId\":" + task.getId()), payload);
        assertTrue(payload.contains("\"actorId\":" + member.getId()), payload);
        assertTrue(payload.contains("\"status\":\"Doing\""), payload);
        assertTrue(payload.contains("\"title\":\"Card\""), payload);
        assertTrue(payload.contains("\"timestamp\":\""), payload);
    }

    // ---------- helpers ----------

    /**
     * The simple broker sends no RECEIPT for SUBSCRIBE, so the first change may be broadcast before
     * the subscription is registered. Repeat the (idempotent) move instead of sleeping a fixed time.
     */
    private String moveUntilReceived(Task task, RecordingFrameHandler frames) throws InterruptedException {
        for (int attempt = 0; attempt < 5; attempt++) {
            taskService.updateStatus(task.getId(), "Doing", member);
            String payload = frames.payloads.poll(1, TimeUnit.SECONDS);
            if (payload != null) {
                return payload;
            }
        }
        throw new AssertionError("expected a board event on the subscription");
    }

    private CompletableFuture<StompSession> connect(String token, RecordingSessionHandler handler) {
        StompHeaders connectHeaders = new StompHeaders();
        connectHeaders.add("Authorization", "Bearer " + token);
        return stompClient.connectAsync("ws://localhost:" + port + "/ws",
                new WebSocketHttpHeaders(), connectHeaders, handler);
    }

    private String topic() {
        return "/topic/teams/" + team.getId() + "/board";
    }

    private String tokenFor(User user) {
        return tokenProvider.gerarToken(user.getEmail());
    }

    private User createUser(String name) {
        return userRepository.save(User.builder()
                .name(name)
                .email(name.toLowerCase() + "-" + UUID.randomUUID() + "@example.com")
                .build());
    }

    /** Captures the "message" header of STOMP ERROR frames sent by the server. */
    private static class RecordingSessionHandler extends StompSessionHandlerAdapter {
        private final CompletableFuture<String> error = new CompletableFuture<>();

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return byte[].class;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            error.complete(headers.getFirst("message"));
        }

        String awaitError() {
            try {
                return error.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new AssertionError("expected a STOMP ERROR frame", e);
            }
        }
    }

    private static class RecordingFrameHandler implements StompFrameHandler {
        private final BlockingQueue<String> payloads = new LinkedBlockingQueue<>();

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return byte[].class;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            payloads.add(new String((byte[]) payload, StandardCharsets.UTF_8));
        }

        String poll() throws InterruptedException {
            return payloads.poll(500, TimeUnit.MILLISECONDS);
        }
    }
}
