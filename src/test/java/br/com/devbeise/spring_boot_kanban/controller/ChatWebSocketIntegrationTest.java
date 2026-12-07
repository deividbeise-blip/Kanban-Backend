package br.com.devbeise.spring_boot_kanban.controller;

import br.com.devbeise.spring_boot_kanban.PostgresIntegrationTest;
import br.com.devbeise.spring_boot_kanban.config.TokenProvider;
import br.com.devbeise.spring_boot_kanban.database.model.Team;
import br.com.devbeise.spring_boot_kanban.database.model.TeamMember;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.ChatMessageRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamMemberRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.UserRepository;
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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Real server on a random port + real PostgreSQL: checks the STOMP auth rules end to end.
 * Overrides the web environment of the base class, so it gets its own Spring context.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "jwt.secret=test-only-secret-with-at-least-32-bytes-0123456789",
        "spring.mail.username=test@example.com",
        "spring.mail.password=test"
})
class ChatWebSocketIntegrationTest extends PostgresIntegrationTest {

    private static final long TIMEOUT_SECONDS = 5;

    @LocalServerPort private int port;

    @Autowired private TokenProvider tokenProvider;
    @Autowired private UserRepository userRepository;
    @Autowired private TeamRepository teamRepository;
    @Autowired private TeamMemberRepository teamMemberRepository;
    @Autowired private ChatMessageRepository chatMessageRepository;

    private WebSocketStompClient stompClient;
    private User member;
    private User outsider;
    private Team team;

    @BeforeEach
    void setUp() {
        stompClient = new WebSocketStompClient(new StandardWebSocketClient());

        member = createUser("Member");
        outsider = createUser("Outsider");
        team = teamRepository.save(Team.builder().name("Chat team").master(member).build());
        teamMemberRepository.save(TeamMember.builder().team(team).user(member).joinedAt(LocalDateTime.now()).build());
    }

    @AfterEach
    void tearDown() {
        stompClient.stop();
    }

    @Test
    void connectWithoutTokenIsRejected() {
        RecordingSessionHandler handler = new RecordingSessionHandler();

        CompletableFuture<StompSession> session = connect(null, handler);

        assertThrows(ExecutionException.class, () -> session.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertEquals("Token de acesso ausente ou inválido.", handler.awaitError());
    }

    @Test
    void connectWithInvalidTokenIsRejected() {
        RecordingSessionHandler handler = new RecordingSessionHandler();

        CompletableFuture<StompSession> session = connect("not-a-valid-jwt", handler);

        assertThrows(ExecutionException.class, () -> session.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertEquals("Token de acesso ausente ou inválido.", handler.awaitError());
    }

    @Test
    void connectWithRefreshTokenIsRejected() {
        RecordingSessionHandler handler = new RecordingSessionHandler();

        CompletableFuture<StompSession> session = connect(tokenProvider.gerarRefreshToken(member.getEmail()), handler);

        assertThrows(ExecutionException.class, () -> session.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertEquals("Token de acesso ausente ou inválido.", handler.awaitError());
    }

    @Test
    void nonMemberCannotSubscribeToTeamChat() throws Exception {
        RecordingSessionHandler handler = new RecordingSessionHandler();
        StompSession session = connect(tokenFor(outsider), handler).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        RecordingFrameHandler frames = new RecordingFrameHandler();

        session.subscribe(topic(), frames);

        assertEquals("Você não faz parte desta equipe.", handler.awaitError());
        assertNull(frames.poll(), "a rejected subscription must not receive messages");
    }

    @Test
    void nonMemberCannotSendToTeamChat() throws Exception {
        RecordingSessionHandler handler = new RecordingSessionHandler();
        StompSession session = connect(tokenFor(outsider), handler).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

        send(session, "/app/teams/" + team.getId() + "/chat", "{\"content\":\"intruder\"}");

        assertEquals("Você não faz parte desta equipe.", handler.awaitError());
        assertTrue(chatMessageRepository.findAll().stream().noneMatch(m -> "intruder".equals(m.getContent())));
    }

    @Test
    void memberReceivesBroadcastOfSavedMessage() throws Exception {
        StompSession session = connect(tokenFor(member), new RecordingSessionHandler())
                .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        RecordingFrameHandler frames = new RecordingFrameHandler();
        session.subscribe(topic(), frames);

        String payload = sendUntilReceived(session, "/app/teams/" + team.getId() + "/chat",
                "{\"content\":\"hello team\"}", frames);
        assertTrue(payload.contains("\"content\":\"hello team\""), payload);
        assertTrue(payload.contains("\"teamId\":" + team.getId()), payload);
        assertTrue(payload.contains("\"senderId\":" + member.getId()), payload);
        assertTrue(payload.contains("\"senderName\":\"" + member.getName() + "\""), payload);
        assertTrue(payload.contains("\"createdAt\":\""), payload);
        assertTrue(chatMessageRepository.findAll().stream().anyMatch(m -> "hello team".equals(m.getContent())));
    }

    @Test
    void invalidContentIsReportedToSenderWithoutClosingConnection() throws Exception {
        StompSession session = connect(tokenFor(member), new RecordingSessionHandler())
                .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        RecordingFrameHandler errors = new RecordingFrameHandler();
        session.subscribe("/user/queue/errors", errors);

        String error = sendUntilReceived(session, "/app/teams/" + team.getId() + "/chat",
                "{\"content\":\"   \"}", errors);

        assertTrue(error.contains("A mensagem não pode estar vazia."), error);
        assertTrue(session.isConnected());
    }

    // ---------- helpers ----------

    private CompletableFuture<StompSession> connect(String token, RecordingSessionHandler handler) {
        StompHeaders connectHeaders = new StompHeaders();
        if (token != null) {
            connectHeaders.add("Authorization", "Bearer " + token);
        }
        return stompClient.connectAsync("ws://localhost:" + port + "/ws",
                new WebSocketHttpHeaders(), connectHeaders, handler);
    }

    private static void send(StompSession session, String destination, String json) {
        StompHeaders headers = new StompHeaders();
        headers.setDestination(destination);
        headers.setContentType(MimeTypeUtils.APPLICATION_JSON);
        session.send(headers, json.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * SUBSCRIBE and SEND are handled on different broker threads and the simple broker sends no
     * RECEIPT for SUBSCRIBE, so the first SEND may be processed before the subscription exists.
     * Resend a few times instead of sleeping for a fixed time.
     */
    private static String sendUntilReceived(StompSession session, String destination, String json,
                                            RecordingFrameHandler frames) throws InterruptedException {
        for (int attempt = 0; attempt < 5; attempt++) {
            send(session, destination, json);
            String payload = frames.payloads.poll(1, TimeUnit.SECONDS);
            if (payload != null) {
                return payload;
            }
        }
        throw new AssertionError("expected a message on the subscription");
    }

    private String topic() {
        return "/topic/teams/" + team.getId() + "/chat";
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
